package com.tibaready.app.ui.create;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.StructuredNote;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.DraftValidator;
import com.tibaready.app.ui.common.Event;
import com.tibaready.app.ui.common.UiState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The new-referral wizard: patient, clinical picture, receiving facility, review. Shared by the
 * four step fragments, which read and write the same {@link ReferralDraft}.
 *
 * <p>The same flow, started at the facility step, sends an existing declined or escalated
 * referral to another facility. In that case the clinical content is not editable here.
 */
public class NewReferralViewModel extends ViewModel implements DataChangeBus.Listener {

    public static final int STEP_PATIENT = 0;
    public static final int STEP_CLINICAL = 1;
    public static final int STEP_FACILITY = 2;
    public static final int STEP_REVIEW = 3;
    public static final int STEP_COUNT = 4;

    /** The AI (or demo) summary as the clinical step should show it. */
    public static final class NoteUi {
        @Nullable public final StructuredNote note;
        /** The author checked it and chose to send it with the referral. */
        public final boolean attached;
        /** The notes changed after it was written, so it may no longer match them. */
        public final boolean stale;

        NoteUi(@Nullable StructuredNote note, boolean attached, boolean stale) {
            this.note = note;
            this.attached = attached;
            this.stale = stale;
        }
    }

    private final ServiceLocator services = ServiceLocator.get();

    private ReferralDraft draft = new ReferralDraft();
    private boolean started;
    @Nullable private StructuredNote candidate;
    @Nullable private String candidateFingerprint;
    /** Counts match requests so that only the answer to the latest one is used. */
    private int matchRequest;
    /** Facility phone numbers from the directory, for the call button on a match. Best effort. */
    private final Map<String, String> phones = new HashMap<>();

    private final MutableLiveData<Integer> step = new MutableLiveData<>(STEP_PATIENT);
    private final MutableLiveData<Map<DraftValidator.Field, DraftValidator.Problem>> problems =
            new MutableLiveData<>(Collections.emptyMap());
    /** Facilities the server finds eligible for the current needs. Data is null until the first answer. */
    private final MutableLiveData<UiState<List<FacilityMatch>>> matches =
            new MutableLiveData<>(UiState.loading(null));
    private final MutableLiveData<List<String>> selectedFacilityIds = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> structuring = new MutableLiveData<>(false);
    private final MutableLiveData<Event<AppError>> structureError = new MutableLiveData<>();
    private final MutableLiveData<NoteUi> noteUi = new MutableLiveData<>(new NoteUi(null, false, false));
    private final MutableLiveData<Boolean> sending = new MutableLiveData<>(false);
    private final MutableLiveData<Event<AppError>> sendError = new MutableLiveData<>();
    private final MutableLiveData<Event<Referral>> created = new MutableLiveData<>();

    public NewReferralViewModel() {
        services.bus.addListener(this);
    }

    /**
     * @param existing a draft to continue from: a re-route of a declined referral, a form filled
     *                 in from speech or a photo, or the draft saved before the system reclaimed
     *                 the app. Null starts an empty referral.
     */
    public void start(@Nullable ReferralDraft existing, int atStep) {
        if (started) {
            return;
        }
        started = true;
        if (existing != null) {
            draft = existing;
            if (draft.structuredNote != null) {
                candidate = draft.structuredNote;
                candidateFingerprint = fingerprint();
            }
            if (draft.receivingFacilityIds == null) {
                draft.receivingFacilityIds = new ArrayList<>();
                draft.receivingFacilityNames = new ArrayList<>();
            }
            if (draft.receivingFacilityIds.isEmpty() && draft.receivingFacilityId != null) {
                draft.receivingFacilityIds.add(draft.receivingFacilityId);
                draft.receivingFacilityNames.add(draft.receivingFacilityName);
            }
            publishSelection();
            int first = draft.isReroute() ? STEP_FACILITY : STEP_PATIENT;
            step.setValue(Math.max(first, Math.min(atStep, STEP_REVIEW)));
            publishNoteUi();
            // A form filled in from speech or a photo arrives with the emergency already chosen.
            if (draft.emergencyType != null && !draft.resourcesEdited && draft.requiredResources.isEmpty()) {
                suggestNeeds();
            }
        }
        loadMatches();
        loadPhones();
    }

    @NonNull
    public ReferralDraft getDraft() {
        return draft;
    }

    public boolean isReroute() {
        return draft.isReroute();
    }

    /** Whether leaving now would lose something the user typed. */
    public boolean hasContent() {
        if (draft.isReroute()) {
            return draft.receivingFacilityId != null;
        }
        return notBlank(draft.patientReference) || notBlank(draft.clinicalNotes) || draft.patientAge != null
                || draft.emergencyType != null || draft.receivingFacilityId != null;
    }

    public LiveData<Integer> getStep() {
        return step;
    }

    public LiveData<Map<DraftValidator.Field, DraftValidator.Problem>> getProblems() {
        return problems;
    }

    public LiveData<UiState<List<FacilityMatch>>> getMatches() {
        return matches;
    }

    /** Facilities chosen to ask, in the order they were chosen. */
    public LiveData<List<String>> getSelectedFacilityIds() {
        return selectedFacilityIds;
    }

    /**
     * How many facilities this referral may ask at once: one against the real backend (and always
     * one for a re-route), several in demo mode, where the first to accept takes the patient.
     */
    public int maxFacilities() {
        return draft.isReroute() ? 1 : Math.max(1, services.referrals.maxFacilitiesPerReferral());
    }

    public LiveData<Boolean> isStructuring() {
        return structuring;
    }

    public LiveData<Event<AppError>> getStructureError() {
        return structureError;
    }

    public LiveData<NoteUi> getNoteUi() {
        return noteUi;
    }

    public LiveData<Boolean> isSending() {
        return sending;
    }

    public LiveData<Event<AppError>> getSendError() {
        return sendError;
    }

    /** The referral as the server returned it, once created or re-routed. */
    public LiveData<Event<Referral>> getCreated() {
        return created;
    }

    @Nullable
    public String phoneOf(@Nullable String facilityId) {
        return facilityId == null ? null : phones.get(facilityId);
    }

    // ---------------------------------------------------------------- navigation

    /** Validates the current step and moves on, or sends the referral from the last step. */
    public void next() {
        int current = currentStep();
        Map<DraftValidator.Field, DraftValidator.Problem> found;
        switch (current) {
            case STEP_PATIENT:
                found = DraftValidator.validatePatient(draft);
                break;
            case STEP_CLINICAL:
                found = DraftValidator.validateClinical(draft);
                break;
            case STEP_FACILITY:
                found = DraftValidator.validateFacility(draft);
                break;
            default:
                submit();
                return;
        }
        problems.setValue(found);
        if (found.isEmpty()) {
            step.setValue(current + 1);
        }
    }

    /** Returns false when there is no earlier step to go back to. */
    public boolean back() {
        if (Boolean.TRUE.equals(sending.getValue())) {
            return true;
        }
        int current = currentStep();
        int first = draft.isReroute() ? STEP_FACILITY : STEP_PATIENT;
        if (current <= first) {
            return false;
        }
        problems.setValue(Collections.emptyMap());
        step.setValue(current - 1);
        return true;
    }

    private int currentStep() {
        Integer value = step.getValue();
        return value == null ? STEP_PATIENT : value;
    }

    // ---------------------------------------------------------------- patient and clinical input

    /** Pre-selects what this kind of emergency usually needs, until the user edits the list. */
    public void onEmergencyChanged() {
        if (!draft.resourcesEdited) {
            suggestNeeds();
        }
    }

    private void suggestNeeds() {
        Set<Capability> suggested = new LinkedHashSet<>(EmergencyType.fromKey(draft.emergencyType).typicalNeeds);
        draft.requiredResources = Capability.toKeys(suggested);
        loadMatches();
    }

    /** Call after any change to the notes the summary was written from. */
    public void onClinicalInputChanged() {
        if (candidate == null) {
            return;
        }
        NoteUi shown = noteUi.getValue();
        boolean stale = isCandidateStale();
        if (stale && draft.structuredNote != null) {
            // Never send a summary that no longer matches the notes it claims to summarise.
            draft.structuredNote = null;
        }
        if (shown == null || shown.stale != stale || shown.attached != (draft.structuredNote != null)) {
            publishNoteUi();
        }
    }

    public void setNoteLanguage(@NonNull String language) {
        draft.noteLanguage = NoteStructurer.LANGUAGE_KISWAHILI.equals(language)
                ? NoteStructurer.LANGUAGE_KISWAHILI : NoteStructurer.LANGUAGE_ENGLISH;
    }

    /**
     * Asks the backend to organise the free-text notes. Only the notes and the language are sent:
     * no patient reference, no facility. Returns false if there is too little to work on.
     */
    public boolean structureNotes() {
        String notes = draft.clinicalNotes == null ? "" : draft.clinicalNotes.trim();
        if (notes.length() < DraftValidator.NOTES_MIN_LENGTH) {
            Map<DraftValidator.Field, DraftValidator.Problem> found = new EnumMap<>(DraftValidator.Field.class);
            found.put(DraftValidator.Field.NOTES, DraftValidator.Problem.REQUIRED);
            problems.setValue(found);
            return false;
        }
        if (Boolean.TRUE.equals(structuring.getValue())) {
            return true;
        }
        structuring.setValue(true);
        final String requestedFor = fingerprint();
        services.notes.structure(notes, draft.noteLanguage, result -> {
            structuring.setValue(false);
            if (result.isSuccess() && result.getData() != null) {
                candidate = result.getData();
                candidateFingerprint = requestedFor;
                draft.structuredNote = null;
                publishNoteUi();
            } else {
                structureError.setValue(new Event<>(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN)));
            }
        });
        return true;
    }

    /** The author has read the summary and wants it sent alongside their own notes. */
    public void attachNote() {
        if (candidate == null || isCandidateStale()) {
            return;
        }
        draft.structuredNote = candidate;
        publishNoteUi();
    }

    public void discardNote() {
        candidate = null;
        candidateFingerprint = null;
        draft.structuredNote = null;
        publishNoteUi();
    }

    private boolean isCandidateStale() {
        return candidate != null && !fingerprint().equals(candidateFingerprint);
    }

    private void publishNoteUi() {
        noteUi.setValue(new NoteUi(candidate, candidate != null && draft.structuredNote == candidate,
                isCandidateStale()));
    }

    /** What the summary is generated from, so any later change to it can be detected. */
    @NonNull
    private String fingerprint() {
        return draft.clinicalNotes == null ? "" : draft.clinicalNotes.trim();
    }

    // ---------------------------------------------------------------- facility choice

    /**
     * Asks the server which facilities are eligible for the chosen needs. With no needs chosen
     * there is nothing to match on, and the list stays empty until one is.
     */
    public void loadMatches() {
        final int request = ++matchRequest;
        UiState<List<FacilityMatch>> current = matches.getValue();
        List<FacilityMatch> previous = current != null ? current.data : null;
        if (draft.requiredResources.isEmpty()) {
            matches.setValue(UiState.success(new ArrayList<>()));
            clearSelectionIfGone(Collections.emptyList());
            return;
        }
        matches.setValue(UiState.loading(previous));
        services.facilities.matchFacilities(new ArrayList<>(draft.requiredResources), draft.emergencyType,
                draft.allowLimited, result -> {
                    if (request != matchRequest) {
                        return; // The needs changed again while this was in flight.
                    }
                    if (result.isSuccess() && result.getData() != null) {
                        List<FacilityMatch> found = result.getData();
                        for (FacilityMatch match : found) {
                            match.declined = draft.declinedFacilityIds.contains(match.facilityId);
                        }
                        matches.setValue(UiState.success(found));
                        clearSelectionIfGone(found);
                    } else {
                        matches.setValue(UiState.error(result.getError() != null
                                ? result.getError() : AppError.of(AppError.Kind.UNKNOWN), previous));
                    }
                });
    }

    private void loadPhones() {
        services.facilities.listReceivingFacilities(result -> {
            if (result.isSuccess() && result.getData() != null) {
                for (Facility facility : result.getData()) {
                    String number = facility.callNumber();
                    if (facility.id != null && number != null) {
                        phones.put(facility.id, number);
                    }
                }
                // Re-publish so cards already on screen gain their call button.
                UiState<List<FacilityMatch>> current = matches.getValue();
                if (current != null && current.data != null && !current.loading) {
                    matches.setValue(UiState.success(current.data));
                }
            }
        });
    }

    public void setNeed(@NonNull Capability capability, boolean needed) {
        Set<Capability> current = new LinkedHashSet<>(Capability.fromKeys(draft.requiredResources));
        if (needed) {
            current.add(capability);
        } else {
            current.remove(capability);
        }
        draft.requiredResources = Capability.toKeys(current);
        draft.resourcesEdited = true;
        loadMatches();
    }

    public void setAllowLimited(boolean allow) {
        if (draft.allowLimited != allow) {
            draft.allowLimited = allow;
            loadMatches();
        }
    }

    /**
     * Chooses the facility to ask. Where only one can be asked it replaces the current choice;
     * where several can, it is added, or removed if it was already chosen.
     *
     * @return false when it was not added because the limit is already reached
     */
    public boolean toggleFacility(@NonNull String facilityId, @Nullable String name) {
        int max = maxFacilities();
        int index = draft.receivingFacilityIds.indexOf(facilityId);
        if (max == 1) {
            draft.receivingFacilityIds.clear();
            draft.receivingFacilityNames.clear();
            draft.receivingFacilityIds.add(facilityId);
            draft.receivingFacilityNames.add(name);
        } else if (index >= 0) {
            draft.receivingFacilityIds.remove(index);
            draft.receivingFacilityNames.remove(index);
        } else if (draft.receivingFacilityIds.size() >= max) {
            return false;
        } else {
            draft.receivingFacilityIds.add(facilityId);
            draft.receivingFacilityNames.add(name);
        }
        draft.escalateWithoutFacility = false;
        publishSelection();
        problems.setValue(Collections.emptyMap());
        return true;
    }

    private void publishSelection() {
        boolean any = !draft.receivingFacilityIds.isEmpty();
        draft.receivingFacilityId = any ? draft.receivingFacilityIds.get(0) : null;
        draft.receivingFacilityName = any ? draft.receivingFacilityNames.get(0) : null;
        selectedFacilityIds.setValue(new ArrayList<>(draft.receivingFacilityIds));
    }

    /**
     * No facility can be chosen: record the referral without one and hand the search to the
     * county referral coordinator. Moves straight to the review step.
     */
    public void chooseEscalation() {
        if (draft.isReroute()) {
            return;
        }
        draft.receivingFacilityIds.clear();
        draft.receivingFacilityNames.clear();
        draft.escalateWithoutFacility = true;
        publishSelection();
        problems.setValue(Collections.emptyMap());
        step.setValue(STEP_REVIEW);
    }

    /** The chosen facilities as the server currently matches them, in the order they were chosen. */
    @NonNull
    public List<FacilityMatch> getSelectedMatches() {
        List<FacilityMatch> selected = new ArrayList<>();
        UiState<List<FacilityMatch>> current = matches.getValue();
        if (current == null || current.data == null) {
            return selected;
        }
        for (String id : draft.receivingFacilityIds) {
            for (FacilityMatch match : current.data) {
                if (id.equals(match.facilityId)) {
                    selected.add(match);
                    break;
                }
            }
        }
        return selected;
    }

    /** A facility that is no longer eligible (its readiness changed, or the needs did) cannot stay chosen. */
    private void clearSelectionIfGone(@NonNull List<FacilityMatch> found) {
        boolean dropped = false;
        for (int i = draft.receivingFacilityIds.size() - 1; i >= 0; i--) {
            boolean stillThere = false;
            for (FacilityMatch match : found) {
                if (draft.receivingFacilityIds.get(i).equals(match.facilityId)) {
                    stillThere = true;
                    break;
                }
            }
            if (!stillThere) {
                draft.receivingFacilityIds.remove(i);
                draft.receivingFacilityNames.remove(i);
                dropped = true;
            }
        }
        if (dropped) {
            publishSelection();
            if (draft.receivingFacilityIds.isEmpty() && currentStep() == STEP_REVIEW) {
                step.setValue(STEP_FACILITY);
            }
        }
    }

    // ---------------------------------------------------------------- sending

    private void submit() {
        if (Boolean.TRUE.equals(sending.getValue())) {
            return;
        }
        Map<DraftValidator.Field, DraftValidator.Problem> found = Collections.emptyMap();
        int failingStep = STEP_FACILITY;
        if (!draft.isReroute()) {
            // Re-check everything: the form may have been restored part-way through.
            found = DraftValidator.validatePatient(draft);
            failingStep = STEP_PATIENT;
            if (found.isEmpty()) {
                found = DraftValidator.validateClinical(draft);
                failingStep = STEP_CLINICAL;
            }
        }
        if (found.isEmpty()) {
            found = DraftValidator.validateFacility(draft);
            failingStep = STEP_FACILITY;
        }
        if (!found.isEmpty()) {
            problems.setValue(found);
            step.setValue(failingStep);
            return;
        }
        sending.setValue(true);
        ResultCallback<Referral> done = result -> {
            sending.setValue(false);
            if (result.isSuccess() && result.getData() != null) {
                created.setValue(new Event<>(result.getData()));
            } else {
                sendError.setValue(new Event<>(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN)));
            }
        };
        if (draft.isReroute()) {
            services.referrals.reroute(draft.rerouteReferralId, draft.receivingFacilityId, done);
        } else if (draft.escalateWithoutFacility) {
            createThenEscalate(done);
        } else {
            services.referrals.createReferral(draft, done);
        }
    }

    /**
     * Two server calls: record the referral, then escalate it. If the second fails the referral
     * still exists as "submitted" and can be escalated from its own screen, so it is reported as
     * created rather than as a failure that would invite sending it twice.
     */
    private void createThenEscalate(@NonNull ResultCallback<Referral> done) {
        services.referrals.createReferral(draft, createdResult -> {
            Referral referral = createdResult.getData();
            if (!createdResult.isSuccess() || referral == null || referral.id == null) {
                done.onResult(createdResult);
                return;
            }
            services.referrals.escalate(referral.id, EscalationReason.NO_ELIGIBLE_FACILITY, null,
                    escalated -> done.onResult(escalated.isSuccess() && escalated.getData() != null
                            ? escalated : Result.success(referral)));
        });
    }

    @Override
    public void onReadinessChanged(@NonNull String facilityId) {
        if (!Boolean.TRUE.equals(sending.getValue())) {
            loadMatches();
        }
    }

    @Override
    protected void onCleared() {
        services.bus.removeListener(this);
    }

    private static boolean notBlank(@Nullable String value) {
        return value != null && !value.trim().isEmpty();
    }
}
