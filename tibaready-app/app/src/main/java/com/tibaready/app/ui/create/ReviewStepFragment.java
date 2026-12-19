package com.tibaready.app.ui.create;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.Urgency;
import com.tibaready.app.databinding.FragmentStepReviewBinding;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Formatters;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.StatusStyle;
import com.tibaready.app.ui.common.Views;

import java.util.ArrayList;
import java.util.List;

/** Step 4: a last look at what will be sent, and to whom, before it goes. */
public class ReviewStepFragment extends Fragment {

    private FragmentStepReviewBinding binding;
    private NewReferralViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStepReviewBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(NewReferralViewModel.class);
        ReferralDraft draft = viewModel.getDraft();

        Urgency urgency = draft.urgency != null ? Urgency.fromKey(draft.urgency) : null;
        binding.reviewUrgency.setVisibility(urgency != null ? View.VISIBLE : View.GONE);
        if (urgency != null) {
            binding.reviewUrgency.setText(Labels.urgency(urgency));
            StatusStyle.of(urgency).applyTo(binding.reviewUrgency);
        }
        binding.reviewEmergency.setText(Labels.emergency(EmergencyType.fromKey(draft.emergencyType)));

        String reference = getString(R.string.format_patient_reference,
                draft.patientReference != null ? draft.patientReference.trim() : "–");
        String details = Formatters.patientDetails(requireContext(), draft.patientAge, draft.pregnancyStatus,
                draft.gestationWeeks, draft.gravida, draft.parity);
        binding.reviewPatient.setText(details.isEmpty() ? reference
                : getString(R.string.format_name_details, reference, details));
        binding.reviewVitals.setText(Formatters.vitalsLine(requireContext(), draft.bpSystolic, draft.bpDiastolic,
                draft.pulse, draft.respRate, draft.temperature, draft.spo2));

        binding.reviewSummaryFlag.setVisibility(draft.structuredNote != null ? View.VISIBLE : View.GONE);
        boolean hasInterventions = draft.interventions != null && !draft.interventions.trim().isEmpty();
        binding.reviewNotes.setText(hasInterventions
                ? getString(R.string.review_notes_with_interventions,
                String.valueOf(draft.clinicalNotes).trim(), draft.interventions.trim())
                : draft.clinicalNotes);
        binding.reviewNeeds.setText(Formatters.capabilityNames(requireContext(), draft.requiredResources));
        binding.reviewExplicit.setText(draft.escalateWithoutFacility
                ? R.string.review_escalation_explained : R.string.review_explicit_acceptance);

        // Readiness can change while this screen is open, so the facility block follows the live match.
        viewModel.getMatches().observe(getViewLifecycleOwner(), matches -> showFacility());
        viewModel.getSendError().observe(getViewLifecycleOwner(), event -> {
            AppError error = event.consume();
            if (error != null) {
                binding.sendError.setText(getString(R.string.review_send_failed,
                        ErrorText.of(requireContext(), error)));
                binding.sendError.setVisibility(View.VISIBLE);
                Views.bringIntoView(binding.sendError);
            }
        });
        viewModel.isSending().observe(getViewLifecycleOwner(), sending -> {
            if (Boolean.TRUE.equals(sending)) {
                binding.sendError.setVisibility(View.GONE);
            }
        });
    }

    private void showFacility() {
        ReferralDraft draft = viewModel.getDraft();
        if (draft.escalateWithoutFacility) {
            binding.reviewFacility.setText(R.string.review_no_facility);
            binding.reviewFacilityMeta.setText(R.string.review_no_facility_meta);
            binding.reviewFacilityWarning.setVisibility(View.GONE);
            return;
        }
        List<FacilityMatch> selected = viewModel.getSelectedMatches();
        boolean several = draft.receivingFacilityNames.size() > 1;
        binding.reviewFacility.setText(several
                ? android.text.TextUtils.join("\n", draft.receivingFacilityNames) : draft.receivingFacilityName);
        if (selected.isEmpty()) {
            binding.reviewFacilityMeta.setText("");
            binding.reviewFacilityWarning.setVisibility(View.GONE);
            return;
        }
        binding.reviewFacilityMeta.setText(several ? getString(R.string.review_first_to_accept)
                : Formatters.facilityMeta(requireContext(), selected.get(0).level, selected.get(0).subCounty));

        List<String> warnings = new ArrayList<>();
        for (FacilityMatch match : selected) {
            List<String> limited = new ArrayList<>();
            for (ReadinessResource resource : Formatters.resourcesFor(draft.requiredResources)) {
                if (match.statusOf(resource) == ReadinessStatus.LIMITED) {
                    limited.add(getString(Labels.resource(resource)));
                }
            }
            if (!limited.isEmpty()) {
                String warning = getString(R.string.review_warning_limited,
                        android.text.TextUtils.join(", ", limited));
                warnings.add(several ? getString(R.string.format_label_value, match.name, warning) : warning);
            }
            if (match.declined) {
                warnings.add(getString(R.string.review_warning_declined));
            }
        }
        binding.reviewFacilityWarning.setVisibility(warnings.isEmpty() ? View.GONE : View.VISIBLE);
        binding.reviewFacilityWarning.setText(android.text.TextUtils.join("\n", warnings));
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
