package com.tibaready.app.ui.detail;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.DeclineReason;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Observations;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDecision;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralEvent;
import com.tibaready.app.data.model.ReferralSide;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.model.Urgency;
import com.tibaready.app.databinding.ActivityReferralDetailBinding;
import com.tibaready.app.databinding.ItemTimelineEventBinding;
import com.tibaready.app.databinding.ItemVitalBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.ReferralPolicy;
import com.tibaready.app.ui.common.BaseActivity;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Formatters;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.PhoneDialer;
import com.tibaready.app.ui.common.StateView;
import com.tibaready.app.ui.common.StatusStyle;
import com.tibaready.app.ui.common.StructuredNoteBinder;
import com.tibaready.app.ui.common.UiState;
import com.tibaready.app.ui.create.NewReferralActivity;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * One referral, seen from either end. The status card at the top answers the question both
 * facilities keep asking: has the receiving facility explicitly agreed to take this patient?
 */
public class ReferralDetailActivity extends BaseActivity {

    private static final String EXTRA_ID = "referral_id";
    /** The backend has no push channel; an open referral is re-read on this interval. */
    private static final long REFRESH_INTERVAL_MS = 15_000;

    private ActivityReferralDetailBinding binding;
    private ReferralDetailViewModel viewModel;
    private StateView stateView;
    @Nullable private Profile profile;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable periodicRefresh = new Runnable() {
        @Override
        public void run() {
            viewModel.refresh();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    @NonNull
    public static Intent newIntent(@NonNull Context context, @NonNull String referralId) {
        return new Intent(context, ReferralDetailActivity.class).putExtra(EXTRA_ID, referralId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String id = getIntent().getStringExtra(EXTRA_ID);
        if (!ensureSignedIn() || id == null) {
            if (id == null) {
                finish();
            }
            return;
        }
        binding = ActivityReferralDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, binding.actionBar);
        stateView = new StateView(binding.state);
        profile = ServiceLocator.get().sessions.getProfile();

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.swipe.setOnRefreshListener(() -> viewModel.refresh());

        viewModel = new ViewModelProvider(this).get(ReferralDetailViewModel.class);
        viewModel.init(id);

        viewModel.getState().observe(this, this::render);
        viewModel.getFacilities().observe(this, loaded -> {
            Referral referral = viewModel.getReferral();
            if (referral != null) {
                renderResources(referral);
                renderFacilities(referral);
            }
        });
        viewModel.isBusy().observe(this, busy -> {
            boolean working = Boolean.TRUE.equals(busy);
            binding.actionProgress.setVisibility(working ? View.VISIBLE : View.INVISIBLE);
            binding.primaryAction.setEnabled(!working);
            binding.secondaryAction.setEnabled(!working);
        });
        viewModel.getActionError().observe(this, event -> {
            AppError error = event.consume();
            if (error != null) {
                showMessage(ErrorText.of(this, error));
            }
        });
        viewModel.getActionDone().observe(this, event -> {
            ReferralPolicy.Action action = event.consume();
            if (action != null) {
                showMessage(getString(doneMessage(action)));
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (viewModel != null) {
            handler.removeCallbacks(periodicRefresh);
            // Straight away as well: coming back from the re-route flow, the referral has moved on.
            handler.post(periodicRefresh);
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(periodicRefresh);
        super.onPause();
    }

    private void showMessage(@NonNull String message) {
        Snackbar snackbar = Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG);
        if (binding.actionBar.getVisibility() == View.VISIBLE) {
            snackbar.setAnchorView(binding.actionBar);
        }
        snackbar.show();
    }

    // ---------------------------------------------------------------- rendering

    private void render(@NonNull UiState<Referral> state) {
        if (!state.loading) {
            binding.swipe.setRefreshing(false);
        }
        Referral referral = state.data;
        if (referral == null) {
            binding.swipe.setVisibility(View.INVISIBLE);
            setActionBarVisible(false);
            if (state.error != null) {
                stateView.showMessage(R.drawable.ic_cloud_off, getString(R.string.detail_error_title),
                        ErrorText.of(this, state.error), () -> viewModel.refresh());
            } else {
                stateView.showLoading();
            }
            return;
        }
        stateView.hide();
        binding.swipe.setVisibility(View.VISIBLE);

        Instant now = Instant.now();
        ZoneId zone = ZoneId.systemDefault();
        renderStatus(referral, now, zone);
        renderPatient(referral);
        renderClinical(referral);
        renderResources(referral);
        renderFacilities(referral);
        renderTimeline(referral, now, zone);
        renderActions(referral);
        binding.reference.setText(referral.reference != null
                ? getString(R.string.detail_reference, referral.reference) : "");
    }

    private void renderStatus(@NonNull Referral referral, @NonNull Instant now, @NonNull ZoneId zone) {
        ReferralStatus status = referral.referralStatus();
        StatusStyle style = StatusStyle.of(status);
        int content = ContextCompat.getColor(this, style.content);
        binding.statusCard.setCardBackgroundColor(ContextCompat.getColor(this, style.container));
        binding.statusIcon.setImageResource(style.icon);
        ImageViewCompat.setImageTintList(binding.statusIcon, ColorStateList.valueOf(content));
        binding.statusTitle.setTextColor(content);
        binding.statusSubtitle.setTextColor(content);
        binding.statusNote.setTextColor(content);
        binding.statusMeta.setTextColor(content);

        String receiving = orUnknown(referral.receivingFacilityName);
        String referring = orUnknown(referral.referringFacilityName);
        boolean iAmReceiving = profile != null && profile.sideOf(referral) == ReferralSide.RECEIVING;
        ReferralDecision decision = referral.latestDecision();

        String title;
        String subtitle;
        String note = null;
        switch (status) {
            case SUBMITTED:
                title = getString(R.string.detail_submitted_title);
                subtitle = getString(R.string.detail_submitted_subtitle);
                break;
            case AWAITING_RESPONSE: {
                Instant since = TimeUtil.parse(referral.updatedAt != null ? referral.updatedAt : referral.submittedAt);
                String waited = since == null ? ""
                        : TimeUtil.formatDuration(Math.max(0, TimeUtil.minutesBetween(since, now)));
                if (iAmReceiving) {
                    boolean canDecide = profile != null && profile.canDecide();
                    title = getString(canDecide
                            ? R.string.detail_pending_receiving_title : R.string.detail_pending_viewer_title);
                    subtitle = canDecide
                            ? getString(R.string.detail_pending_receiving_subtitle, referring, waited)
                            : getString(R.string.detail_pending_viewer_subtitle);
                } else if (referral.isAwaitingSeveral()) {
                    title = getString(R.string.detail_pending_several_title, referral.askedFacilityNames.size());
                    subtitle = getString(R.string.detail_pending_several_subtitle,
                            android.text.TextUtils.join(", ", referral.askedFacilityNames), waited);
                } else {
                    title = getString(R.string.detail_pending_referring_title, receiving);
                    subtitle = getString(R.string.detail_pending_referring_subtitle, waited);
                }
                break;
            }
            case ACCEPTED:
                title = getString(R.string.detail_accepted_title, receiving);
                subtitle = getString(iAmReceiving
                        ? R.string.detail_accepted_receiving_subtitle
                        : R.string.detail_accepted_referring_subtitle);
                note = decision != null && !decision.isDecline() ? decision.reasonNotes : null;
                if (referral.acceptedElsewhere) {
                    title = getString(R.string.detail_released_title);
                    subtitle = getString(R.string.detail_released_subtitle);
                    note = null;
                } else if (!iAmReceiving && referral.releasedFacilityNames != null
                        && !referral.releasedFacilityNames.isEmpty()) {
                    subtitle = subtitle + "\n\n" + getString(R.string.detail_released_others,
                            android.text.TextUtils.join(", ", referral.releasedFacilityNames));
                }
                break;
            case DECLINED: {
                String decliner = decision != null && decision.receivingFacilityName != null
                        ? decision.receivingFacilityName : receiving;
                title = getString(R.string.detail_declined_title, decliner);
                String reason = getString(Labels.declineReason(
                        DeclineReason.fromKey(decision != null ? decision.declineReason : null)));
                subtitle = iAmReceiving
                        ? getString(R.string.detail_declined_receiving_subtitle, reason)
                        : getString(R.string.detail_declined_referring_subtitle, reason);
                note = decision != null ? decision.reasonNotes : null;
                break;
            }
            case TRANSFERRED:
                title = getString(R.string.detail_transferred_title, receiving);
                subtitle = getString(iAmReceiving
                        ? R.string.detail_transferred_receiving_subtitle
                        : R.string.detail_transferred_referring_subtitle);
                break;
            case IN_TRANSIT:
                title = getString(R.string.detail_transit_title, receiving);
                subtitle = getString(iAmReceiving
                        ? R.string.detail_transit_receiving_subtitle
                        : R.string.detail_transit_referring_subtitle);
                break;
            case ARRIVED:
                title = getString(R.string.detail_arrived_title, receiving);
                subtitle = getString(iAmReceiving
                        ? R.string.detail_arrived_receiving_subtitle
                        : R.string.detail_arrived_referring_subtitle);
                break;
            case COMPLETED:
                title = getString(R.string.detail_completed_title);
                subtitle = getString(R.string.detail_completed_subtitle, receiving);
                break;
            case ESCALATED:
                title = getString(R.string.detail_escalated_title);
                subtitle = getString(iAmReceiving
                        ? R.string.detail_escalated_receiving_subtitle
                        : R.string.detail_escalated_referring_subtitle);
                break;
            default:
                title = getString(R.string.status_unknown);
                subtitle = getString(R.string.detail_unknown_subtitle);
                break;
        }
        binding.statusTitle.setText(title);
        binding.statusSubtitle.setText(subtitle);
        binding.statusSubtitle.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        boolean hasNote = note != null && !note.trim().isEmpty();
        binding.statusNote.setVisibility(hasNote ? View.VISIBLE : View.GONE);
        binding.statusNote.setText(hasNote ? getString(R.string.format_quote, note.trim()) : null);

        List<String> meta = new ArrayList<>();
        Instant submitted = TimeUtil.parse(referral.submittedAt);
        if (submitted != null) {
            meta.add(getString(R.string.detail_meta_sent, TimeUtil.dateTime(submitted, now, zone)));
        }
        Instant updated = TimeUtil.parse(referral.updatedAt);
        if (updated != null && status != ReferralStatus.SUBMITTED && status != ReferralStatus.AWAITING_RESPONSE) {
            meta.add(getString(R.string.detail_meta_updated, TimeUtil.dateTime(updated, now, zone)));
        }
        binding.statusMeta.setText(Formatters.join(meta));
    }

    private void renderPatient(@NonNull Referral referral) {
        Observations obs = referral.observations();
        Urgency urgency = obs.urgency();
        binding.urgency.setVisibility(urgency != null ? View.VISIBLE : View.GONE);
        if (urgency != null) {
            binding.urgency.setText(Labels.urgency(urgency));
            StatusStyle.of(urgency).applyTo(binding.urgency);
        }
        binding.emergency.setText(Labels.emergency(referral.emergency()));
        binding.patientReference.setText(getString(R.string.format_patient_reference,
                referral.patientReference != null ? referral.patientReference : "–"));
        String details = Formatters.patientDetails(this, obs);
        binding.patientDetails.setText(details);
        binding.patientDetails.setVisibility(details.isEmpty() ? View.GONE : View.VISIBLE);

        binding.vitals.removeAllViews();
        if (obs.bpSystolic() != null && obs.bpDiastolic() != null) {
            addVital(getString(R.string.format_bp_value, obs.bpSystolic(), obs.bpDiastolic()), R.string.vital_bp);
        }
        if (obs.pulse() != null) {
            addVital(String.valueOf(obs.pulse()), R.string.vital_pulse);
        }
        if (obs.respRate() != null) {
            addVital(String.valueOf(obs.respRate()), R.string.vital_resp_rate);
        }
        if (obs.temperature() != null) {
            addVital(getString(R.string.format_temperature_value, Formatters.temperature(obs.temperature())),
                    R.string.vital_temperature);
        }
        if (obs.spo2() != null) {
            addVital(getString(R.string.format_percent, obs.spo2()), R.string.vital_spo2);
        }
        boolean anyVitals = binding.vitals.getChildCount() > 0;
        binding.vitals.setVisibility(anyVitals ? View.VISIBLE : View.GONE);
        binding.vitalsNone.setVisibility(anyVitals ? View.GONE : View.VISIBLE);
    }

    private void addVital(@NonNull String value, @StringRes int label) {
        ItemVitalBinding vital = ItemVitalBinding.inflate(LayoutInflater.from(this), binding.vitals, false);
        vital.vitalValue.setText(value);
        vital.vitalLabel.setText(label);
        vital.getRoot().setContentDescription(getString(R.string.format_label_value, getString(label), value));
        binding.vitals.addView(vital.getRoot());
    }

    private void renderClinical(@NonNull Referral referral) {
        // The AI summary is kept apart from what the clinician wrote, and is only ever stored
        // after the referring clinician has read and confirmed it.
        boolean hasSummary = referral.aiStructuredNotes != null && referral.clinicianConfirmed;
        // The receiving doctor is shown what the notes leave out, so they know what to ask on the phone.
        StructuredNoteBinder.bind(binding.structured, hasSummary ? referral.aiStructuredNotes : null, true);
        binding.notesDivider.setVisibility(hasSummary ? View.VISIBLE : View.GONE);
        binding.notesLabel.setVisibility(hasSummary ? View.VISIBLE : View.GONE);

        StringBuilder notes = new StringBuilder();
        appendParagraph(notes, referral.presentingComplaint);
        appendParagraph(notes, referral.relevantHistory);
        appendParagraph(notes, referral.originalNotes);
        binding.notes.setText(notes.length() > 0 ? notes : getString(R.string.detail_no_notes));

        boolean hasInterventions = referral.interventionsDocumented != null
                && !referral.interventionsDocumented.trim().isEmpty();
        binding.interventionsLabel.setVisibility(hasInterventions ? View.VISIBLE : View.GONE);
        binding.interventions.setVisibility(hasInterventions ? View.VISIBLE : View.GONE);
        binding.interventions.setText(hasInterventions ? referral.interventionsDocumented.trim() : null);
    }

    private static void appendParagraph(@NonNull StringBuilder builder, @Nullable String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        if (builder.length() > 0) {
            builder.append("\n\n");
        }
        builder.append(text.trim());
    }

    /**
     * What the patient needs. While a receiving clinician is deciding, each need is shown beside
     * what their own facility last reported, so a stale or unavailable resource is noticed before
     * anyone commits to taking the patient.
     */
    private void renderResources(@NonNull Referral referral) {
        binding.resources.setText(Formatters.capabilityNames(this, referral.requiredResources));
        List<ReadinessResource> behind = Formatters.resourcesFor(referral.requiredResources);
        Facility mine = profile != null ? viewModel.facility(profile.facilityId) : null;
        boolean deciding = profile != null && profile.sideOf(referral) == ReferralSide.RECEIVING
                && referral.referralStatus() == ReferralStatus.AWAITING_RESPONSE
                && mine != null && mine.readiness != null && !behind.isEmpty();
        binding.resourcesHint.setVisibility(deciding ? View.VISIBLE : View.GONE);
        if (deciding) {
            CharSequence lines = Formatters.readinessLines(this, behind, mine.readiness);
            binding.resourcesHint.setText(android.text.TextUtils.concat(
                    getString(R.string.detail_own_readiness), "\n", lines));
        }
    }

    private void renderFacilities(@NonNull Referral referral) {
        Facility from = viewModel.facility(referral.referringFacilityId);
        Facility to = viewModel.facility(referral.receivingFacilityId);

        binding.fromName.setText(orUnknown(referral.referringFacilityName));
        binding.fromDetail.setText(from != null ? Formatters.facilityMeta(this, from.level, from.subCounty) : "");
        String fromPhone = from != null ? from.callNumber() : null;
        binding.callFrom.setVisibility(PhoneDialer.hasNumber(fromPhone) ? View.VISIBLE : View.GONE);
        binding.callFrom.setOnClickListener(v -> PhoneDialer.dial(this, fromPhone));

        Profile viewer = ServiceLocator.get().sessions.getProfile();
        if (referral.isAwaitingSeveral() && (viewer == null || viewer.sideOf(referral) != ReferralSide.RECEIVING)) {
            binding.toName.setText(android.text.TextUtils.join("\n", referral.askedFacilityNames));
            binding.toDetail.setText(R.string.detail_to_several);
        } else {
            binding.toName.setText(referral.receivingFacilityId == null
                    ? getString(R.string.detail_no_facility) : orUnknown(referral.receivingFacilityName));
            binding.toDetail.setText(to != null ? Formatters.facilityMeta(this, to.level, to.subCounty) : "");
        }
        String toPhone = to != null ? to.callNumber() : null;
        binding.callTo.setVisibility(PhoneDialer.hasNumber(toPhone) ? View.VISIBLE : View.GONE);
        binding.callTo.setOnClickListener(v -> PhoneDialer.dial(this, toPhone));
    }

    private void renderTimeline(@NonNull Referral referral, @NonNull Instant now, @NonNull ZoneId zone) {
        List<ReferralEvent> events = referral.events != null
                ? new ArrayList<>(referral.events) : new ArrayList<>();
        Collections.sort(events, (a, b) -> String.valueOf(a.createdAt).compareTo(String.valueOf(b.createdAt)));
        binding.timeline.removeAllViews();
        int latestColor = MaterialColors.getColor(binding.timeline, androidx.appcompat.R.attr.colorPrimary);
        int earlierColor = MaterialColors.getColor(binding.timeline, com.google.android.material.R.attr.colorOutline);
        for (int i = 0; i < events.size(); i++) {
            ReferralEvent event = events.get(i);
            boolean latest = i == events.size() - 1;
            ItemTimelineEventBinding row = ItemTimelineEventBinding.inflate(
                    LayoutInflater.from(this), binding.timeline, false);
            int title = Labels.event(event.eventType);
            row.title.setText(title != 0 ? title : R.string.event_other);
            List<String> meta = new ArrayList<>();
            if (event.responsibleUserName != null && !event.responsibleUserName.isEmpty()) {
                meta.add(event.responsibleUserName);
            }
            if (event.facilityName != null && !event.facilityName.isEmpty()) {
                meta.add(event.facilityName);
            }
            Instant at = TimeUtil.parse(event.createdAt);
            if (at != null) {
                meta.add(TimeUtil.dateTime(at, now, zone));
            }
            row.meta.setText(Formatters.join(meta));
            boolean hasNote = event.notes != null && !event.notes.trim().isEmpty();
            row.note.setVisibility(hasNote ? View.VISIBLE : View.GONE);
            row.note.setText(hasNote ? getString(R.string.format_quote, event.notes.trim()) : null);
            row.dot.setBackgroundTintList(ColorStateList.valueOf(latest ? latestColor : earlierColor));
            row.line.setVisibility(latest ? View.INVISIBLE : View.VISIBLE);
            binding.timeline.addView(row.getRoot());
        }
    }

    @NonNull
    private String orUnknown(@Nullable String name) {
        return name != null && !name.isEmpty() ? name : getString(R.string.facility_unknown);
    }

    // ---------------------------------------------------------------- actions

    private void renderActions(@NonNull Referral referral) {
        // The server enforces the same rules; this only decides which buttons are offered.
        Set<ReferralPolicy.Action> allowed = ReferralPolicy.allowedActions(profile, referral);
        if (allowed.isEmpty()) {
            setActionBarVisible(false);
            return;
        }
        setActionBarVisible(true);
        binding.primaryAction.setVisibility(View.GONE);
        binding.secondaryAction.setVisibility(View.GONE);

        if (allowed.contains(ReferralPolicy.Action.ACCEPT)) {
            primary(R.string.action_accept, R.drawable.ic_check, () ->
                    new AcceptSheet().show(getSupportFragmentManager(), "accept"));
        }
        if (allowed.contains(ReferralPolicy.Action.DECLINE)) {
            secondary(R.string.action_decline, () ->
                    new DeclineSheet().show(getSupportFragmentManager(), "decline"));
        }
        if (allowed.contains(ReferralPolicy.Action.MARK_TRANSFERRED)) {
            primary(R.string.action_mark_transferred, R.drawable.ic_local_shipping, () ->
                    confirm(R.string.transferred_title, R.string.transferred_message,
                            R.string.transferred_confirm, viewModel::markTransferred));
        }
        if (allowed.contains(ReferralPolicy.Action.MARK_IN_TRANSIT)) {
            primary(R.string.action_mark_in_transit, R.drawable.ic_local_shipping, () ->
                    confirm(R.string.in_transit_title, R.string.in_transit_message,
                            R.string.in_transit_confirm, viewModel::markInTransit));
        }
        if (allowed.contains(ReferralPolicy.Action.MARK_ARRIVED)) {
            primary(R.string.action_mark_arrived, R.drawable.ic_done_all, () ->
                    confirm(R.string.arrived_title, R.string.arrived_message,
                            R.string.arrived_confirm, viewModel::markArrived));
        }
        if (allowed.contains(ReferralPolicy.Action.COMPLETE)) {
            primary(R.string.action_complete, R.drawable.ic_done_all, () ->
                    confirm(R.string.complete_title, R.string.complete_message,
                            R.string.complete_confirm, viewModel::complete));
        }
        if (allowed.contains(ReferralPolicy.Action.REROUTE)) {
            primary(R.string.action_reroute, R.drawable.ic_swap_horiz, () ->
                    startActivity(NewReferralActivity.newRerouteIntent(this, ReferralDraft.rerouteOf(referral))));
        }
        if (allowed.contains(ReferralPolicy.Action.ESCALATE)) {
            secondary(R.string.action_escalate, () -> chooseEscalationReason(referral));
        }
    }

    private void setActionBarVisible(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (binding.actionBar.getVisibility() != visibility) {
            binding.actionBar.setVisibility(visibility);
            EdgeInsets.refresh(binding.root);
        }
    }

    private void primary(@StringRes int label, int icon, @NonNull Runnable action) {
        binding.primaryAction.setVisibility(View.VISIBLE);
        binding.primaryAction.setText(label);
        binding.primaryAction.setIconResource(icon);
        binding.primaryAction.setOnClickListener(v -> action.run());
    }

    private void secondary(@StringRes int label, @NonNull Runnable action) {
        binding.secondaryAction.setVisibility(View.VISIBLE);
        binding.secondaryAction.setText(label);
        binding.secondaryAction.setOnClickListener(v -> action.run());
    }

    /** Every status step is a statement other people act on, so each one is confirmed. */
    private void confirm(@StringRes int title, @StringRes int message, @StringRes int positive,
                         @NonNull Runnable onConfirm) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton(R.string.action_not_now, null)
                .setPositiveButton(positive, (dialog, which) -> onConfirm.run())
                .show();
    }

    private void chooseEscalationReason(@NonNull Referral referral) {
        List<EscalationReason> reasons = new ArrayList<>();
        ReferralStatus status = referral.referralStatus();
        if (status == ReferralStatus.AWAITING_RESPONSE) {
            reasons.add(EscalationReason.NO_RESPONSE);
        }
        if (status == ReferralStatus.DECLINED) {
            reasons.add(EscalationReason.MULTIPLE_DECLINES);
        }
        reasons.add(EscalationReason.NO_ELIGIBLE_FACILITY);
        reasons.add(EscalationReason.RESOURCES_UNAVAILABLE);
        reasons.add(EscalationReason.READINESS_UNKNOWN);
        reasons.add(EscalationReason.OTHER);
        String[] labels = new String[reasons.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getString(Labels.escalationReason(reasons.get(i)));
        }
        final int[] selected = {0};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.escalate_title)
                .setSingleChoiceItems(labels, 0, (dialog, which) -> selected[0] = which)
                .setNegativeButton(R.string.action_not_now, null)
                .setPositiveButton(R.string.escalate_confirm, (dialog, which) ->
                        viewModel.escalate(reasons.get(selected[0]), labels[selected[0]]))
                .show();
    }

    @StringRes
    private static int doneMessage(@NonNull ReferralPolicy.Action action) {
        switch (action) {
            case ACCEPT:
                return R.string.done_accepted;
            case DECLINE:
                return R.string.done_declined;
            case MARK_TRANSFERRED:
                return R.string.done_transferred;
            case MARK_IN_TRANSIT:
                return R.string.done_in_transit;
            case MARK_ARRIVED:
                return R.string.done_arrived;
            case COMPLETE:
                return R.string.done_completed;
            default:
                return R.string.done_escalated;
        }
    }
}
