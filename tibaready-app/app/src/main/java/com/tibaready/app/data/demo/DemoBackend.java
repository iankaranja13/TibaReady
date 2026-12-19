package com.tibaready.app.data.demo;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.DeclineReason;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityCapability;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.Observations;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessCell;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDecision;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralEvent;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.model.StructuredNote;
import com.tibaready.app.data.model.Urgency;
import com.tibaready.app.data.remote.GsonFactory;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.FacilityRepository;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.data.repo.ReferralExtractor;
import com.tibaready.app.data.repo.ReferralRepository;
import com.tibaready.app.data.session.SessionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An in-memory backend with sample facilities and referrals, used when the app is built without
 * an API URL. It applies the same referral rules as the real backend (who may decide, which
 * status may follow which, how matching treats stale readiness) so both sides can be walked
 * through end to end. All facilities, staff and patient references here are fictional, and the
 * data resets whenever the app process restarts.
 */
public final class DemoBackend {

    private static final long LATENCY_MS = 350;
    /**
     * How long a sample facility with nobody signed in takes to answer a new referral. Stands in
     * for the receiving clinician, and for a "first acceptance wins" rule on a server.
     */
    private static final long SIMULATED_RESPONSE_MS = 9_000;
    /** Demo only: how many facilities one referral may ask at once. */
    static final int MAX_FACILITIES = 3;
    /** Readiness older than this is treated as unknown, as on the real backend. */
    private static final Duration FRESHNESS = Duration.ofHours(12);

    static final String FACILITY_HEALTH_CENTRE = "demo-fac-1";
    static final String FACILITY_COUNTY_HOSPITAL = "demo-fac-2";
    static final String FACILITY_MATERNITY = "demo-fac-3";
    static final String FACILITY_SUB_COUNTY = "demo-fac-4";

    public final AuthRepository auth = new DemoAuth();
    public final ReferralRepository referralRepository = new DemoReferrals();
    public final FacilityRepository facilityRepository = new DemoFacilities();
    public final NoteStructurer notes = (text, language, callback) ->
            deliver(callback, Result.success(DemoNoteStructurer.structure(text)));
    public final ReferralExtractor capture = (request, callback) ->
            deliver(callback, Result.success(DemoReferralExtractor.extract(request)));

    private final SessionManager sessions;
    private final DataChangeBus bus;
    private final Handler handler;
    private final Gson gson = GsonFactory.create();

    private final Map<String, Facility> facilities = new LinkedHashMap<>();
    private final List<Referral> referrals = new ArrayList<>();
    private int sequence = 100;

    public DemoBackend(@NonNull SessionManager sessions, @NonNull DataChangeBus bus) {
        this(sessions, bus, new Handler(Looper.getMainLooper()));
    }

    /** @param handler where results are delivered; null delivers them synchronously (unit tests) */
    DemoBackend(@NonNull SessionManager sessions, @NonNull DataChangeBus bus, @Nullable Handler handler) {
        this.sessions = sessions;
        this.bus = bus;
        this.handler = handler;
        seed(Instant.now());
    }

    // ---------------------------------------------------------------- auth

    private final class DemoAuth implements AuthRepository {

        @Override
        public void signIn(@NonNull String email, @NonNull String password,
                           @NonNull ResultCallback<Profile> callback) {
            // Demo mode has no accounts; the sign-in screen offers the two sample users instead.
            deliver(callback, Result.failure(AppError.of(AppError.Kind.UNAUTHORIZED)));
        }

        @Override
        public void signInDemo(@NonNull DemoUser user, @NonNull ResultCallback<Profile> callback) {
            Profile profile = new Profile();
            profile.permissions = new Profile.Permissions();
            profile.permissions.canUpdateReadiness = true;
            profile.permissions.canViewClinicalData = true;
            profile.countyName = "Demo County";
            if (user == DemoUser.REFERRING_NURSE) {
                profile.id = "demo-user-nurse";
                profile.email = "nurse@demo.invalid";
                profile.fullName = "Sample Nurse";
                profile.designation = "Registered Nurse";
                profile.role = "nurse";
                profile.facilityId = FACILITY_HEALTH_CENTRE;
            } else {
                profile.id = "demo-user-doctor";
                profile.email = "doctor@demo.invalid";
                profile.fullName = "Sample Obstetrician";
                profile.designation = "On-call Obstetrician";
                profile.role = "on_call_obstetrician";
                profile.facilityId = FACILITY_COUNTY_HOSPITAL;
            }
            Facility home = facilities.get(profile.facilityId);
            profile.facilityName = home != null ? home.name : null;
            profile.homeFacility = export(home, Instant.now());
            sessions.setProfile(profile);
            deliver(callback, Result.success(profile));
        }

        @Override
        public void refreshProfile(@NonNull ResultCallback<Profile> callback) {
            Profile profile = sessions.getProfile();
            if (profile == null) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.UNAUTHORIZED)));
                return;
            }
            profile.homeFacility = export(facilities.get(profile.facilityId), Instant.now());
            sessions.setProfile(profile);
            deliver(callback, Result.success(profile));
        }

        @Override
        public void signOut(@NonNull ResultCallback<Void> callback) {
            sessions.signOut(false);
            deliver(callback, Result.success(null));
        }
    }

    // ---------------------------------------------------------------- facilities

    private final class DemoFacilities implements FacilityRepository {

        @Override
        public void listReceivingFacilities(@NonNull ResultCallback<List<Facility>> callback) {
            Profile me = sessions.getProfile();
            Instant now = Instant.now();
            List<Facility> result = new ArrayList<>();
            for (Facility facility : facilities.values()) {
                if (facility.canReceiveReferrals && facility.isActive()
                        && (me == null || !facility.id.equals(me.facilityId))) {
                    result.add(export(facility, now));
                }
            }
            Collections.sort(result, (a, b) -> a.name.compareToIgnoreCase(b.name));
            deliver(callback, Result.success(result));
        }

        @Override
        public void getFacility(@NonNull String id, @NonNull ResultCallback<Facility> callback) {
            Facility facility = facilities.get(id);
            deliver(callback, facility == null
                    ? Result.failure(AppError.of(AppError.Kind.NOT_FOUND))
                    : Result.success(export(facility, Instant.now())));
        }

        @Override
        public void matchFacilities(@NonNull List<String> capabilityKeys, @Nullable String emergencyCategory,
                                    boolean allowLimited, @NonNull ResultCallback<List<FacilityMatch>> callback) {
            Profile me = sessions.getProfile();
            if (capabilityKeys.isEmpty()) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.VALIDATION,
                        "Choose at least one thing the patient needs.")));
                return;
            }
            deliver(callback, Result.success(
                    match(capabilityKeys, allowLimited, me != null ? me.facilityId : null, Instant.now())));
        }

        @Override
        public void updateReadiness(@NonNull String facilityId,
                                    @NonNull Map<ReadinessResource, ReadinessStatus> statuses,
                                    @NonNull ResultCallback<Facility> callback) {
            Profile me = sessions.getProfile();
            Facility facility = facilities.get(facilityId);
            if (me == null || facility == null || !facilityId.equals(me.facilityId)) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "You can only update readiness for your own facility.")));
                return;
            }
            Instant now = Instant.now();
            for (Map.Entry<ReadinessResource, ReadinessStatus> entry : statuses.entrySet()) {
                if (entry.getValue() == ReadinessStatus.UNKNOWN) {
                    continue;
                }
                ReadinessCell cell = new ReadinessCell();
                cell.status = entry.getValue().key;
                cell.lastUpdated = TimeUtil.toIso(now);
                cell.updatedBy = me.fullName;
                facility.readiness.put(entry.getKey().key, cell);
            }
            Facility exported = export(facility, now);
            me.homeFacility = exported;
            sessions.setProfile(me);
            bus.publishReadinessChange(facilityId);
            deliver(callback, Result.success(exported));
        }
    }

    /** The backend's matching rule, restated: active, approved, every capability verified, readiness fresh. */
    @NonNull
    List<FacilityMatch> match(@NonNull List<String> capabilityKeys, boolean allowLimited,
                              @Nullable String excludeFacilityId, @NonNull Instant now) {
        List<FacilityMatch> matches = new ArrayList<>();
        for (Facility stored : facilities.values()) {
            if (stored.id.equals(excludeFacilityId) || !stored.receivesMaternalEmergencies()) {
                continue;
            }
            Facility facility = export(stored, now);
            List<String> verified = facility.verifiedCapabilityKeys();
            boolean eligible = true;
            Map<String, ReadinessCell> relevant = new LinkedHashMap<>();
            for (String key : capabilityKeys) {
                Capability capability = Capability.fromKey(key);
                if (capability == null || !verified.contains(key)) {
                    eligible = false;
                    break;
                }
                if (capability.resource == null) {
                    continue;
                }
                ReadinessStatus status = facility.readinessOf(capability.resource);
                if (status != ReadinessStatus.AVAILABLE
                        && !(allowLimited && status == ReadinessStatus.LIMITED)) {
                    eligible = false;
                    break;
                }
                ReadinessCell cell = new ReadinessCell();
                cell.status = status.key;
                ReadinessCell source = facility.cell(capability.resource);
                cell.lastUpdated = source != null ? source.lastUpdated : null;
                relevant.put(capability.resource.key, cell);
            }
            if (!eligible) {
                continue;
            }
            FacilityMatch match = new FacilityMatch();
            match.facilityId = facility.id;
            match.name = facility.name;
            match.level = facility.level;
            match.subCounty = facility.subCounty;
            match.registrationCode = facility.registrationCode;
            match.verifiedCapabilities = verified;
            match.readiness = relevant;
            matches.add(match);
        }
        Collections.sort(matches, (a, b) -> {
            if (a.limitedCount() != b.limitedCount()) {
                return Integer.compare(a.limitedCount(), b.limitedCount());
            }
            if (a.level != b.level) {
                return Integer.compare(b.level, a.level);
            }
            return a.name.compareToIgnoreCase(b.name);
        });
        return matches;
    }

    // ---------------------------------------------------------------- referrals

    private final class DemoReferrals implements ReferralRepository {

        @Override
        public void listReferrals(@NonNull ResultCallback<List<Referral>> callback) {
            Profile me = sessions.getProfile();
            List<Referral> visible = new ArrayList<>();
            for (Referral referral : referrals) {
                if (isVisibleTo(referral, me)) {
                    visible.add(summary(referral, me));
                }
            }
            Collections.sort(visible, (a, b) -> String.valueOf(b.submittedAt).compareTo(String.valueOf(a.submittedAt)));
            deliver(callback, Result.success(visible));
        }

        @Override
        public void getReferral(@NonNull String id, @NonNull ResultCallback<Referral> callback) {
            Referral referral = find(id);
            if (referral == null || !isVisibleTo(referral, sessions.getProfile())) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.NOT_FOUND)));
                return;
            }
            deliver(callback, Result.success(view(referral, sessions.getProfile())));
        }

        @Override
        public int maxFacilitiesPerReferral() {
            return MAX_FACILITIES;
        }

        @Override
        public void createReferral(@NonNull ReferralDraft draft, @NonNull ResultCallback<Referral> callback) {
            Profile me = sessions.getProfile();
            if (me == null || !me.canInitiate()) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "Your facility is not set up to send referrals.")));
                return;
            }
            if (blank(draft.patientReference)) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.VALIDATION,
                        "A patient reference is required.")));
                return;
            }
            Instant now = Instant.now();
            Referral referral = new Referral();
            referral.id = "demo-ref-" + (++sequence);
            referral.reference = String.format(Locale.ENGLISH, "REF-DEMO-%03d", sequence);
            referral.patientReference = draft.patientReference.trim();
            referral.emergencyCategory = EmergencyType.fromKey(draft.emergencyType).key;
            referral.referringFacilityId = me.facilityId;
            referral.referringFacilityName = facilityName(me.facilityId);
            referral.originalNotes = text(draft.clinicalNotes);
            referral.interventionsDocumented = text(draft.interventions);
            referral.presentingComplaint = "";
            referral.relevantHistory = "";
            referral.clinicalObservations = Observations.fromDraft(draft);
            referral.requiredResources = new ArrayList<>(draft.requiredResources);
            referral.aiStructuredNotes = copy(draft.structuredNote, StructuredNote.class);
            referral.clinicianConfirmed = draft.structuredNote != null;
            referral.events = new ArrayList<>();
            referral.decisions = new ArrayList<>();
            referral.status = ReferralStatus.SUBMITTED.key;
            referral.submittedAt = TimeUtil.toIso(now);
            event(referral, ReferralEvent.CREATED, me.fullName, me.facilityId, null, now);
            event(referral, ReferralEvent.SUBMITTED, me.fullName, me.facilityId, null, now);
            List<String> askIds = new ArrayList<>();
            if (draft.receivingFacilityIds != null) {
                for (String askId : draft.receivingFacilityIds) {
                    if (askId != null && !askIds.contains(askId)) {
                        askIds.add(askId);
                    }
                }
            }
            if (askIds.isEmpty() && draft.receivingFacilityId != null) {
                askIds.add(draft.receivingFacilityId);
            }
            if (askIds.size() > MAX_FACILITIES) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.VALIDATION,
                        "A referral can ask at most " + MAX_FACILITIES + " facilities at once.")));
                return;
            }
            // Notified last-to-first so the referral ends up pointing at the first one chosen.
            for (int i = askIds.size() - 1; i >= 0; i--) {
                AppError problem = sendTo(referral, askIds.get(i), now);
                if (problem != null) {
                    deliver(callback, Result.failure(problem));
                    return;
                }
            }
            if (askIds.size() > 1) {
                referral.askedFacilityIds = askIds;
                referral.askedFacilityNames = new ArrayList<>();
                for (String askId : askIds) {
                    referral.askedFacilityNames.add(facilityName(askId));
                }
            }
            referral.updatedAt = TimeUtil.toIso(now);
            referrals.add(referral);
            finish(referral, ReferralChange.Type.CREATED, callback);
            if (handler != null && !askIds.isEmpty()) {
                final String createdId = referral.id;
                handler.postDelayed(() -> simulateAcceptance(createdId), SIMULATED_RESPONSE_MS);
            }
        }

        @Override
        public void accept(@NonNull String id, @Nullable String note, @NonNull ResultCallback<Referral> callback) {
            decide(id, true, null, note, callback);
        }

        @Override
        public void decline(@NonNull String id, @NonNull String reasonKey, @NonNull String reasonText,
                            @NonNull ResultCallback<Referral> callback) {
            if (blank(reasonText)) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.VALIDATION,
                        "A reason is required when declining a referral.")));
                return;
            }
            decide(id, false, DeclineReason.fromKey(reasonKey).key, reasonText, callback);
        }

        private void decide(@NonNull String id, boolean accept, @Nullable String declineReason,
                            @Nullable String note, @NonNull ResultCallback<Referral> callback) {
            Profile me = sessions.getProfile();
            Referral referral = find(id);
            if (me == null || referral == null || !isVisibleTo(referral, me)) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.NOT_FOUND)));
                return;
            }
            boolean asked = referral.askedFacilityIds != null && referral.askedFacilityIds.contains(me.facilityId);
            if (!(asked || me.facilityId.equals(referral.receivingFacilityId)) || !me.canDecide()) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "Only authorised clinicians at the receiving facility can accept or decline.")));
                return;
            }
            // Judged on the referral as this facility sees it: one that has already declined, or
            // was released because another accepted, can no longer answer.
            if (view(referral, me).referralStatus() != ReferralStatus.AWAITING_RESPONSE
                    || (asked && !stillDeciding(referral, null).contains(me.facilityId))) {
                deliver(callback, Result.failure(wrongState(view(referral, me), "awaiting a response")));
                return;
            }
            Instant now = Instant.now();
            ReferralDecision decision = new ReferralDecision();
            decision.id = "demo-dec-" + (++sequence);
            decision.receivingFacilityId = me.facilityId;
            decision.receivingFacilityName = facilityName(me.facilityId);
            decision.decision = accept ? ReferralDecision.ACCEPTED : ReferralDecision.DECLINED;
            decision.declineReason = declineReason;
            decision.reasonNotes = text(note);
            decision.createdAt = TimeUtil.toIso(now);
            referral.decisions.add(decision);
            event(referral, accept ? ReferralEvent.ACCEPTED : ReferralEvent.DECLINED,
                    me.fullName, me.facilityId, note, now);
            List<String> others = stillDeciding(referral, me.facilityId);
            if (!accept && !others.isEmpty()) {
                // Others were asked too and have not answered: the referral stays open for them.
                if (referral.declinedByFacilityIds == null) {
                    referral.declinedByFacilityIds = new ArrayList<>();
                }
                referral.declinedByFacilityIds.add(me.facilityId);
                if (me.facilityId.equals(referral.receivingFacilityId)) {
                    referral.receivingFacilityId = others.get(0);
                    referral.receivingFacilityName = facilityName(others.get(0));
                }
                referral.updatedAt = TimeUtil.toIso(now);
                finish(referral, ReferralChange.Type.UPDATED, callback);
                return;
            }
            referral.status = accept ? ReferralStatus.ACCEPTED.key : ReferralStatus.DECLINED.key;
            // First acceptance wins: whoever answers first becomes the receiving facility.
            referral.receivingFacilityId = me.facilityId;
            referral.receivingFacilityName = facilityName(me.facilityId);
            if (accept) {
                releaseOthers(referral, now);
            }
            if (!accept && referral.askedFacilityIds == null && referral.declinedFacilityIds().size() >= 2) {
                // As on the real backend: a second facility saying no brings in the county coordinator.
                referral.status = ReferralStatus.ESCALATED.key;
                referral.isEscalated = true;
                event(referral, ReferralEvent.ESCALATED, null, null,
                        "Escalated automatically: declined by more than one facility.", now);
            }
            referral.updatedAt = TimeUtil.toIso(now);
            finish(referral, ReferralChange.Type.UPDATED, callback);
        }

        @Override
        public void updateStatus(@NonNull String id, @NonNull ReferralStatus status, @Nullable String note,
                                 @NonNull ResultCallback<Referral> callback) {
            Profile me = sessions.getProfile();
            Referral referral = find(id);
            if (me == null || referral == null || !isVisibleTo(referral, me)) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.NOT_FOUND)));
                return;
            }
            ReferralStatus current = referral.referralStatus();
            boolean referringSide = me.facilityId.equals(referral.referringFacilityId);
            boolean receivingSide = me.facilityId.equals(referral.receivingFacilityId);
            boolean allowedFrom;
            boolean allowedSide;
            String eventType;
            switch (status) {
                case TRANSFERRED:
                    allowedFrom = current == ReferralStatus.ACCEPTED;
                    allowedSide = referringSide;
                    eventType = ReferralEvent.TRANSFERRED;
                    break;
                case IN_TRANSIT:
                    allowedFrom = current == ReferralStatus.TRANSFERRED;
                    allowedSide = referringSide;
                    eventType = ReferralEvent.IN_TRANSIT;
                    break;
                case ARRIVED:
                    allowedFrom = current == ReferralStatus.TRANSFERRED || current == ReferralStatus.IN_TRANSIT;
                    allowedSide = receivingSide;
                    eventType = ReferralEvent.ARRIVED;
                    break;
                case COMPLETED:
                    allowedFrom = current == ReferralStatus.ARRIVED;
                    allowedSide = receivingSide;
                    eventType = ReferralEvent.COMPLETED;
                    break;
                default:
                    deliver(callback, Result.failure(new AppError(AppError.Kind.VALIDATION,
                            "That status cannot be set here.")));
                    return;
            }
            if (!allowedSide) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "Your facility cannot make this update.")));
                return;
            }
            if (!allowedFrom) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.CONFLICT,
                        "Referral is '" + current.key + "'; it cannot move to '" + status.key + "'.")));
                return;
            }
            Instant now = Instant.now();
            referral.status = status.key;
            referral.updatedAt = TimeUtil.toIso(now);
            event(referral, eventType, me.fullName, me.facilityId, note, now);
            finish(referral, ReferralChange.Type.UPDATED, callback);
        }

        @Override
        public void escalate(@NonNull String id, @NonNull EscalationReason reason, @Nullable String note,
                             @NonNull ResultCallback<Referral> callback) {
            Profile me = sessions.getProfile();
            Referral referral = find(id);
            if (me == null || referral == null || !isVisibleTo(referral, me)) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.NOT_FOUND)));
                return;
            }
            if (!me.facilityId.equals(referral.referringFacilityId)) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "Only the referring facility can escalate this referral.")));
                return;
            }
            ReferralStatus current = referral.referralStatus();
            if (current != ReferralStatus.SUBMITTED && current != ReferralStatus.AWAITING_RESPONSE
                    && current != ReferralStatus.DECLINED) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.CONFLICT,
                        "Referral is '" + current.key + "' and cannot be escalated.")));
                return;
            }
            Instant now = Instant.now();
            referral.status = ReferralStatus.ESCALATED.key;
            referral.isEscalated = true;
            referral.updatedAt = TimeUtil.toIso(now);
            event(referral, ReferralEvent.ESCALATED, me.fullName, me.facilityId, note, now);
            finish(referral, ReferralChange.Type.UPDATED, callback);
        }

        @Override
        public void reroute(@NonNull String id, @NonNull String receivingFacilityId,
                            @NonNull ResultCallback<Referral> callback) {
            Profile me = sessions.getProfile();
            Referral referral = find(id);
            if (me == null || referral == null || !isVisibleTo(referral, me)) {
                deliver(callback, Result.failure(AppError.of(AppError.Kind.NOT_FOUND)));
                return;
            }
            if (!me.facilityId.equals(referral.referringFacilityId)) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.FORBIDDEN,
                        "Only the referring facility can send this referral elsewhere.")));
                return;
            }
            ReferralStatus current = referral.referralStatus();
            if (current != ReferralStatus.DECLINED && current != ReferralStatus.ESCALATED) {
                deliver(callback, Result.failure(new AppError(AppError.Kind.CONFLICT,
                        "Referral is '" + current.key + "' and cannot be sent to another facility.")));
                return;
            }
            Instant now = Instant.now();
            AppError problem = sendTo(referral, receivingFacilityId, now);
            if (problem != null) {
                deliver(callback, Result.failure(problem));
                return;
            }
            // A re-route is a fresh request to one facility.
            referral.askedFacilityIds = null;
            referral.askedFacilityNames = null;
            referral.declinedByFacilityIds = null;
            referral.releasedFacilityNames = null;
            referral.updatedAt = TimeUtil.toIso(now);
            finish(referral, ReferralChange.Type.UPDATED, callback);
        }

        private void finish(@NonNull Referral referral, @NonNull ReferralChange.Type type,
                            @NonNull ResultCallback<Referral> callback) {
            Referral exported = view(referral, sessions.getProfile());
            bus.publishReferralChange(new ReferralChange(type, exported, true));
            deliver(callback, Result.success(exported));
        }
    }

    // ---------------------------------------------------------------- asking several facilities (demo only)

    /** Asked facilities, other than {@code exceptId}, that have not yet said no. */
    @NonNull
    private static List<String> stillDeciding(@NonNull Referral referral, @Nullable String exceptId) {
        List<String> ids = new ArrayList<>();
        if (referral.askedFacilityIds == null) {
            return ids;
        }
        for (String id : referral.askedFacilityIds) {
            boolean declined = referral.declinedByFacilityIds != null && referral.declinedByFacilityIds.contains(id);
            if (!declined && !id.equals(exceptId)) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** One facility has accepted: tell every other facility that was still deciding to stand down. */
    private void releaseOthers(@NonNull Referral referral, @NonNull Instant now) {
        List<String> names = new ArrayList<>();
        for (String id : stillDeciding(referral, referral.receivingFacilityId)) {
            names.add(facilityName(id));
        }
        if (names.isEmpty()) {
            return;
        }
        referral.releasedFacilityNames = names;
        event(referral, ReferralEvent.RELEASED, null, null, String.join(", ", names), now);
    }

    /**
     * Plays the part of a receiving facility that has nobody signed in on this phone: the first
     * such facility that was asked accepts. The county hospital is left alone, because the demo's
     * receiving doctor works there and answers its requests by hand.
     */
    private void simulateAcceptance(@NonNull String referralId) {
        Referral referral = find(referralId);
        if (referral == null || referral.referralStatus() != ReferralStatus.AWAITING_RESPONSE) {
            return;
        }
        List<String> candidates = referral.askedFacilityIds != null ? stillDeciding(referral, null)
                : new ArrayList<>(Collections.singletonList(referral.receivingFacilityId));
        candidates.remove(FACILITY_COUNTY_HOSPITAL);
        if (candidates.isEmpty() || facilities.get(candidates.get(0)) == null) {
            return;
        }
        String responderId = candidates.get(0);
        Instant now = Instant.now();
        String clinician = "Sample Duty Clinician";
        String note = "Accepted. Bring the patient straight to the maternity unit; we are getting ready.";
        ReferralDecision decision = new ReferralDecision();
        decision.id = "demo-dec-" + (++sequence);
        decision.receivingFacilityId = responderId;
        decision.receivingFacilityName = facilityName(responderId);
        decision.decision = ReferralDecision.ACCEPTED;
        decision.reasonNotes = note;
        decision.createdAt = TimeUtil.toIso(now);
        referral.decisions.add(decision);
        referral.status = ReferralStatus.ACCEPTED.key;
        referral.receivingFacilityId = responderId;
        referral.receivingFacilityName = facilityName(responderId);
        referral.updatedAt = TimeUtil.toIso(now);
        event(referral, ReferralEvent.ACCEPTED, clinician, responderId, note, now);
        releaseOthers(referral, now);
        // Not local: this is another facility acting, so whoever is signed in is alerted.
        bus.publishReferralChange(new ReferralChange(ReferralChange.Type.UPDATED,
                view(referral, sessions.getProfile()), false));
    }

    /**
     * The referral as one user's facility sees it. When several facilities were asked, each sees
     * it as its own request: open while it can still answer, declined once it has said no, and
     * marked "accepted elsewhere" once another facility has accepted.
     */
    @NonNull
    private Referral view(@NonNull Referral stored, @Nullable Profile viewer) {
        Referral out = copy(stored, Referral.class);
        applyPerspective(out, stored, viewer);
        return out;
    }

    private void applyPerspective(@NonNull Referral out, @NonNull Referral stored, @Nullable Profile viewer) {
        String mine = viewer != null ? viewer.facilityId : null;
        if (mine == null || stored.askedFacilityIds == null || !stored.askedFacilityIds.contains(mine)) {
            return;
        }
        boolean iDeclined = stored.declinedByFacilityIds != null && stored.declinedByFacilityIds.contains(mine);
        ReferralStatus status = stored.referralStatus();
        if (iDeclined) {
            out.status = ReferralStatus.DECLINED.key;
            out.receivingFacilityId = mine;
            out.receivingFacilityName = facilityName(mine);
        } else if (status == ReferralStatus.AWAITING_RESPONSE) {
            out.receivingFacilityId = mine;
            out.receivingFacilityName = facilityName(mine);
        } else if (!mine.equals(stored.receivingFacilityId)) {
            out.acceptedElsewhere = true;
        }
    }

    /** Points the referral at a receiving facility and notifies it. Returns the reason if it cannot. */
    @Nullable
    private AppError sendTo(@NonNull Referral referral, @NonNull String facilityId, @NonNull Instant now) {
        Facility target = facilities.get(facilityId);
        if (target == null || !target.receivesMaternalEmergencies()) {
            return new AppError(AppError.Kind.VALIDATION, "That facility cannot receive maternal emergency referrals.");
        }
        if (facilityId.equals(referral.referringFacilityId)) {
            return new AppError(AppError.Kind.VALIDATION, "A facility cannot refer to itself.");
        }
        referral.receivingFacilityId = facilityId;
        referral.receivingFacilityName = target.name;
        referral.status = ReferralStatus.AWAITING_RESPONSE.key;
        event(referral, ReferralEvent.FACILITY_NOTIFIED, null, facilityId, null, now);
        return null;
    }

    @NonNull
    private static AppError wrongState(@NonNull Referral referral, @NonNull String expected) {
        return new AppError(AppError.Kind.CONFLICT,
                "Referral is '" + referral.status + "', not " + expected + ".");
    }

    private void event(@NonNull Referral referral, @NonNull String type, @Nullable String userName,
                       @Nullable String facilityId, @Nullable String notes, @NonNull Instant at) {
        ReferralEvent event = new ReferralEvent();
        event.id = "demo-evt-" + (++sequence);
        event.eventType = type;
        event.responsibleUserName = userName;
        event.facilityName = facilityId != null ? facilityName(facilityId) : null;
        event.notes = text(notes);
        event.createdAt = TimeUtil.toIso(at);
        referral.events.add(event);
    }

    private static boolean isVisibleTo(@NonNull Referral referral, @Nullable Profile me) {
        return me != null && me.facilityId != null
                && (me.facilityId.equals(referral.referringFacilityId)
                || me.facilityId.equals(referral.receivingFacilityId)
                || (referral.askedFacilityIds != null && referral.askedFacilityIds.contains(me.facilityId)));
    }

    @Nullable
    private Referral find(@NonNull String id) {
        for (Referral referral : referrals) {
            if (id.equals(referral.id)) {
                return referral;
            }
        }
        return null;
    }

    /** What the list endpoint returns: the summary block, with no clinical content. */
    @NonNull
    private Referral summary(@NonNull Referral stored, @Nullable Profile viewer) {
        Referral summary = new Referral();
        summary.id = stored.id;
        summary.reference = stored.reference;
        summary.patientReference = stored.patientReference;
        summary.emergencyCategory = stored.emergencyCategory;
        summary.referringFacilityId = stored.referringFacilityId;
        summary.referringFacilityName = stored.referringFacilityName;
        summary.receivingFacilityId = stored.receivingFacilityId;
        summary.receivingFacilityName = stored.receivingFacilityName;
        summary.status = stored.status;
        summary.submittedAt = stored.submittedAt;
        summary.updatedAt = stored.updatedAt;
        summary.isEscalated = stored.isEscalated;
        summary.askedFacilityIds = stored.askedFacilityIds;
        summary.askedFacilityNames = stored.askedFacilityNames;
        summary.releasedFacilityNames = stored.releasedFacilityNames;
        applyPerspective(summary, stored, viewer);
        return summary;
    }

    /** A copy with effective readiness worked out for "now", as the real facility endpoint does. */
    @Nullable
    private Facility export(@Nullable Facility stored, @NonNull Instant now) {
        if (stored == null) {
            return null;
        }
        Facility facility = copy(stored, Facility.class);
        Map<String, ReadinessCell> cells = new LinkedHashMap<>();
        for (ReadinessResource resource : ReadinessResource.values()) {
            ReadinessCell cell = facility.readiness != null ? facility.readiness.get(resource.key) : null;
            if (cell == null) {
                cell = new ReadinessCell();
                cell.status = ReadinessStatus.UNKNOWN.key;
            }
            Instant updated = TimeUtil.parse(cell.lastUpdated);
            cell.isStale = updated != null && Duration.between(updated, now).compareTo(FRESHNESS) > 0;
            cell.effectiveStatus = updated == null || cell.isStale ? ReadinessStatus.UNKNOWN.key : cell.status;
            cells.put(resource.key, cell);
        }
        facility.readiness = cells;
        return facility;
    }

    @Nullable
    private <T> T copy(@Nullable T value, @NonNull Class<T> type) {
        return value == null ? null : gson.fromJson(gson.toJson(value), type);
    }

    private <T> void deliver(@NonNull ResultCallback<T> callback, @NonNull Result<T> result) {
        if (handler == null) {
            callback.onResult(result);
        } else {
            handler.postDelayed(() -> callback.onResult(result), LATENCY_MS);
        }
    }

    @Nullable
    private String facilityName(@Nullable String facilityId) {
        Facility facility = facilityId != null ? facilities.get(facilityId) : null;
        return facility != null ? facility.name : null;
    }

    private static boolean blank(@Nullable String s) {
        return s == null || s.trim().isEmpty();
    }

    @NonNull
    private static String text(@Nullable String s) {
        return s == null ? "" : s.trim();
    }

    // ---------------------------------------------------------------- sample data

    private void seed(@NonNull Instant now) {
        Facility healthCentre = facility(FACILITY_HEALTH_CENTRE, "Mwangaza Health Centre (sample)", "DEMO-001", 3,
                "Mashariki", "+254700000101", true, false);
        capabilities(healthCentre, Capability.BEMONC, Capability.MATERNITY);
        readiness(healthCentre, ReadinessResource.MATERNITY_BEDS, ReadinessStatus.AVAILABLE, now.minus(Duration.ofHours(3)), "Sample Nurse");

        Facility county = facility(FACILITY_COUNTY_HOSPITAL, "Bonde County Referral Hospital (sample)", "DEMO-002", 5,
                "Kati", "+254700000102", true, true);
        capabilities(county, Capability.CEMONC, Capability.BEMONC, Capability.BLOOD_TRANSFUSION,
                Capability.OPERATING_THEATRE, Capability.ANAESTHESIA, Capability.OBSTETRIC_SERVICES,
                Capability.MATERNITY, Capability.CRITICAL_CARE, Capability.NEONATAL_CARE, Capability.LABORATORY);
        Instant recent = now.minus(Duration.ofMinutes(40));
        for (ReadinessResource resource : ReadinessResource.values()) {
            readiness(county, resource, ReadinessStatus.AVAILABLE, recent, "Sample Obstetrician");
        }
        readiness(county, ReadinessResource.CRITICAL_CARE, ReadinessStatus.LIMITED, recent, "Sample Obstetrician");

        Facility maternity = facility(FACILITY_MATERNITY, "Tumaini Maternity Hospital (sample)", "DEMO-003", 4,
                "Magharibi", "+254700000103", false, true);
        capabilities(maternity, Capability.CEMONC, Capability.BLOOD_TRANSFUSION, Capability.OPERATING_THEATRE,
                Capability.ANAESTHESIA, Capability.OBSTETRIC_SERVICES, Capability.MATERNITY, Capability.NEONATAL_CARE);
        Instant earlier = now.minus(Duration.ofHours(2));
        readiness(maternity, ReadinessResource.OPERATING_THEATRE, ReadinessStatus.AVAILABLE, earlier, "Sample Matron");
        readiness(maternity, ReadinessResource.ANAESTHESIA, ReadinessStatus.AVAILABLE, earlier, "Sample Matron");
        readiness(maternity, ReadinessResource.OBSTETRIC_STAFF, ReadinessStatus.AVAILABLE, earlier, "Sample Matron");
        readiness(maternity, ReadinessResource.MATERNITY_BEDS, ReadinessStatus.LIMITED, earlier, "Sample Matron");
        readiness(maternity, ReadinessResource.NEONATAL_SUPPORT, ReadinessStatus.AVAILABLE, earlier, "Sample Matron");
        // Reported yesterday: too old to rely on, so it shows as unknown and is not matched.
        readiness(maternity, ReadinessResource.BLOOD_TRANSFUSION, ReadinessStatus.AVAILABLE,
                now.minus(Duration.ofHours(26)), "Sample Matron");

        Facility subCounty = facility(FACILITY_SUB_COUNTY, "Kusini Sub-County Hospital (sample)", "DEMO-004", 4,
                "Kusini", "+254700000104", true, true);
        capabilities(subCounty, Capability.BEMONC, Capability.OBSTETRIC_SERVICES, Capability.MATERNITY,
                Capability.OPERATING_THEATRE, Capability.ANAESTHESIA, Capability.LABORATORY);
        readiness(subCounty, ReadinessResource.OPERATING_THEATRE, ReadinessStatus.UNAVAILABLE, recent, "Sample Clinician");
        readiness(subCounty, ReadinessResource.ANAESTHESIA, ReadinessStatus.UNAVAILABLE, recent, "Sample Clinician");
        readiness(subCounty, ReadinessResource.OBSTETRIC_STAFF, ReadinessStatus.AVAILABLE, recent, "Sample Clinician");
        readiness(subCounty, ReadinessResource.MATERNITY_BEDS, ReadinessStatus.AVAILABLE, recent, "Sample Clinician");

        // 1. Waiting for the county hospital to answer.
        Referral waiting = sample("MHC-2026-0412", EmergencyType.PPH, now.minus(Duration.ofMinutes(9)),
                "Delivered 40 min ago. Heavy bleeding, estimated 900 ml. Uterus not well contracted."
                        + " BP 88/52, pulse 128.",
                "Oxytocin 10 IU IM given. IV fluids running. Uterine massage ongoing.",
                Urgency.CRITICAL, 27, PregnancyStatus.POSTPARTUM, null, 3, 3, 88, 52, 128,
                Capability.BLOOD_TRANSFUSION, Capability.OPERATING_THEATRE, Capability.OBSTETRIC_SERVICES);
        notify(waiting, FACILITY_COUNTY_HOSPITAL, now.minus(Duration.ofMinutes(9)));

        // 2. Declined by the maternity hospital: the referring nurse has to find somewhere else.
        Referral declined = sample("MHC-2026-0409", EmergencyType.ECLAMPSIA, now.minus(Duration.ofMinutes(50)),
                "36 weeks. Severe headache and blurred vision since morning. BP 172/114. One convulsion at 10:20.",
                "Magnesium sulphate loading dose given at 10:30.",
                Urgency.CRITICAL, 19, PregnancyStatus.ANTENATAL, 36, 1, 0, 172, 114, 104,
                Capability.OBSTETRIC_SERVICES, Capability.CRITICAL_CARE);
        notify(declined, FACILITY_MATERNITY, now.minus(Duration.ofMinutes(50)));
        decision(declined, FACILITY_MATERNITY, false, DeclineReason.SERVICE_UNAVAILABLE,
                "No critical care service here. Try the county referral hospital.",
                "Sample Matron", now.minus(Duration.ofMinutes(38)));

        // 3. Accepted: the county hospital is expecting the patient; not yet handed over.
        Referral accepted = sample("MHC-2026-0411", EmergencyType.OBSTRUCTED_LABOUR, now.minus(Duration.ofMinutes(75)),
                "Term. In labour 18 hours, no descent for 3 hours. Fetal heart 164.",
                "IV fluids started. Catheter inserted.",
                Urgency.URGENT, 23, PregnancyStatus.IN_LABOUR, 39, 1, 0, 118, 76, 96,
                Capability.OPERATING_THEATRE, Capability.ANAESTHESIA, Capability.OBSTETRIC_SERVICES);
        notify(accepted, FACILITY_COUNTY_HOSPITAL, now.minus(Duration.ofMinutes(75)));
        decision(accepted, FACILITY_COUNTY_HOSPITAL, true, null,
                "Theatre team alerted. Bring straight to maternity theatre.",
                "Sample Obstetrician", now.minus(Duration.ofMinutes(62)));

        // 4. On the way to the county hospital.
        Referral onTheWay = sample("MHC-2026-0410", EmergencyType.APH, now.minus(Duration.ofHours(2)),
                "32 weeks. Painless bleeding, about 300 ml. Fetal movements felt.",
                "IV access secured. Left lateral position.",
                Urgency.URGENT, 31, PregnancyStatus.ANTENATAL, 32, 4, 3, 104, 66, 108,
                Capability.BLOOD_TRANSFUSION, Capability.OPERATING_THEATRE, Capability.OBSTETRIC_SERVICES);
        notify(onTheWay, FACILITY_COUNTY_HOSPITAL, now.minus(Duration.ofHours(2)));
        decision(onTheWay, FACILITY_COUNTY_HOSPITAL, true, null, "Accepted. Blood being cross-matched.",
                "Sample Obstetrician", now.minus(Duration.ofMinutes(105)));
        step(onTheWay, ReferralStatus.TRANSFERRED, ReferralEvent.TRANSFERRED, "Sample Nurse",
                FACILITY_HEALTH_CENTRE, "Handed to ambulance crew with referral letter.", now.minus(Duration.ofMinutes(55)));
        step(onTheWay, ReferralStatus.IN_TRANSIT, ReferralEvent.IN_TRANSIT, "Sample Nurse",
                FACILITY_HEALTH_CENTRE, null, now.minus(Duration.ofMinutes(50)));

        // 5. Finished yesterday.
        Referral done = sample("MHC-2026-0398", EmergencyType.SEPSIS, now.minus(Duration.ofHours(27)),
                "Day 4 after delivery. Fever 39.2, foul lochia, lower abdominal pain.",
                "First dose of IV antibiotics given.",
                Urgency.URGENT, 34, PregnancyStatus.POSTPARTUM, null, 5, 5, 96, 60, 118,
                Capability.OBSTETRIC_SERVICES);
        notify(done, FACILITY_COUNTY_HOSPITAL, now.minus(Duration.ofHours(27)));
        decision(done, FACILITY_COUNTY_HOSPITAL, true, null, "Accepted.", "Sample Obstetrician",
                now.minus(Duration.ofHours(26)));
        step(done, ReferralStatus.TRANSFERRED, ReferralEvent.TRANSFERRED, "Sample Nurse", FACILITY_HEALTH_CENTRE,
                null, now.minus(Duration.ofMinutes(25 * 60 + 30)));
        step(done, ReferralStatus.ARRIVED, ReferralEvent.ARRIVED, "Sample Obstetrician", FACILITY_COUNTY_HOSPITAL,
                null, now.minus(Duration.ofHours(25)));
        step(done, ReferralStatus.COMPLETED, ReferralEvent.COMPLETED, "Sample Obstetrician", FACILITY_COUNTY_HOSPITAL,
                "Admitted to maternity ward.", now.minus(Duration.ofHours(24)));
    }

    @NonNull
    private Facility facility(@NonNull String id, @NonNull String name, @NonNull String code, int level,
                              @NonNull String subCounty, @NonNull String phone, boolean initiates, boolean receives) {
        Facility facility = new Facility();
        facility.id = id;
        facility.name = name;
        facility.registrationCode = code;
        facility.level = level;
        facility.facilityType = "public";
        facility.countyName = "Demo County";
        facility.subCounty = subCounty;
        facility.phone = phone;
        facility.adminStatus = Facility.STATUS_ACTIVE;
        facility.canInitiateReferrals = initiates;
        facility.canReceiveReferrals = receives;
        facility.canReceiveMaternalEmergencies = receives;
        facility.contacts = new ArrayList<>();
        facility.capabilities = new ArrayList<>();
        facility.readiness = new LinkedHashMap<>();
        facilities.put(id, facility);
        return facility;
    }

    private static void capabilities(@NonNull Facility facility, @NonNull Capability... verified) {
        for (Capability capability : verified) {
            FacilityCapability entry = new FacilityCapability();
            entry.capability = capability.key;
            entry.declared = true;
            entry.verificationStatus = FacilityCapability.VERIFIED;
            facility.capabilities.add(entry);
        }
    }

    private static void readiness(@NonNull Facility facility, @NonNull ReadinessResource resource,
                                  @NonNull ReadinessStatus status, @NonNull Instant at, @NonNull String by) {
        ReadinessCell cell = new ReadinessCell();
        cell.status = status.key;
        cell.lastUpdated = TimeUtil.toIso(at);
        cell.updatedBy = by;
        facility.readiness.put(resource.key, cell);
    }

    @NonNull
    private Referral sample(@NonNull String patientReference, @NonNull EmergencyType type, @NonNull Instant at,
                            @NonNull String notes, @NonNull String interventions, @NonNull Urgency urgency,
                            int age, @NonNull PregnancyStatus pregnancy, @Nullable Integer gestation,
                            int gravida, int parity, int systolic, int diastolic, int pulse,
                            @NonNull Capability... needs) {
        ReferralDraft draft = new ReferralDraft();
        draft.patientAge = age;
        draft.pregnancyStatus = pregnancy.key;
        draft.gestationWeeks = gestation;
        draft.gravida = gravida;
        draft.parity = parity;
        draft.urgency = urgency.key;
        draft.bpSystolic = systolic;
        draft.bpDiastolic = diastolic;
        draft.pulse = pulse;

        Referral referral = new Referral();
        referral.id = "demo-ref-" + (++sequence);
        referral.reference = String.format(Locale.ENGLISH, "REF-DEMO-%03d", sequence);
        referral.patientReference = patientReference;
        referral.emergencyCategory = type.key;
        referral.referringFacilityId = FACILITY_HEALTH_CENTRE;
        referral.referringFacilityName = facilityName(FACILITY_HEALTH_CENTRE);
        referral.status = ReferralStatus.SUBMITTED.key;
        referral.submittedAt = TimeUtil.toIso(at);
        referral.updatedAt = referral.submittedAt;
        referral.originalNotes = notes;
        referral.interventionsDocumented = interventions;
        referral.presentingComplaint = "";
        referral.relevantHistory = "";
        referral.clinicalObservations = Observations.fromDraft(draft);
        referral.requiredResources = new ArrayList<>();
        for (Capability need : needs) {
            referral.requiredResources.add(need.key);
        }
        referral.events = new ArrayList<>();
        referral.decisions = new ArrayList<>();
        event(referral, ReferralEvent.CREATED, "Sample Nurse", FACILITY_HEALTH_CENTRE, null, at);
        event(referral, ReferralEvent.SUBMITTED, "Sample Nurse", FACILITY_HEALTH_CENTRE, null, at);
        referrals.add(referral);
        return referral;
    }

    private void notify(@NonNull Referral referral, @NonNull String facilityId, @NonNull Instant at) {
        referral.receivingFacilityId = facilityId;
        referral.receivingFacilityName = facilityName(facilityId);
        referral.status = ReferralStatus.AWAITING_RESPONSE.key;
        referral.updatedAt = TimeUtil.toIso(at);
        event(referral, ReferralEvent.FACILITY_NOTIFIED, null, facilityId, null, at);
    }

    private void decision(@NonNull Referral referral, @NonNull String facilityId, boolean accept,
                          @Nullable DeclineReason reason, @NonNull String notes, @NonNull String by,
                          @NonNull Instant at) {
        ReferralDecision decision = new ReferralDecision();
        decision.id = "demo-dec-" + (++sequence);
        decision.receivingFacilityId = facilityId;
        decision.receivingFacilityName = facilityName(facilityId);
        decision.decision = accept ? ReferralDecision.ACCEPTED : ReferralDecision.DECLINED;
        decision.declineReason = reason != null ? reason.key : null;
        decision.reasonNotes = notes;
        decision.createdAt = TimeUtil.toIso(at);
        referral.decisions.add(decision);
        step(referral, accept ? ReferralStatus.ACCEPTED : ReferralStatus.DECLINED,
                accept ? ReferralEvent.ACCEPTED : ReferralEvent.DECLINED, by, facilityId, notes, at);
    }

    private void step(@NonNull Referral referral, @NonNull ReferralStatus status, @NonNull String eventType,
                      @NonNull String by, @NonNull String facilityId, @Nullable String notes, @NonNull Instant at) {
        referral.status = status.key;
        referral.updatedAt = TimeUtil.toIso(at);
        event(referral, eventType, by, facilityId, notes, at);
    }
}
