package com.tibaready.app.ui.create;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.textfield.TextInputLayout;
import com.tibaready.app.R;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.Urgency;
import com.tibaready.app.databinding.FragmentStepPatientBinding;
import com.tibaready.app.domain.DraftValidator;
import com.tibaready.app.ui.common.Inputs;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.Views;

import java.util.Map;

/** Step 1: who the patient is and what kind of emergency this is. */
public class PatientStepFragment extends Fragment {

    private FragmentStepPatientBinding binding;
    private NewReferralViewModel viewModel;
    private ReferralDraft draft;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStepPatientBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(NewReferralViewModel.class);
        draft = viewModel.getDraft();

        // Fill from the draft before attaching listeners, so restoring does not count as editing.
        binding.name.setText(draft.patientReference);
        binding.age.setText(Inputs.text(draft.patientAge));
        binding.gestation.setText(Inputs.text(draft.gestationWeeks));
        binding.gravida.setText(Inputs.text(draft.gravida));
        binding.parity.setText(Inputs.text(draft.parity));

        Inputs.onChange(binding.name, text -> {
            draft.patientReference = text;
            binding.nameLayout.setError(null);
        });
        Inputs.onChange(binding.age, text -> {
            draft.patientAge = Inputs.parseInt(text);
            binding.ageLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.gestation, text -> {
            draft.gestationWeeks = Inputs.parseInt(text);
            binding.gestationLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.gravida, text -> {
            draft.gravida = Inputs.parseInt(text);
            binding.gravidaLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.parity, text -> {
            draft.parity = Inputs.parseInt(text);
            binding.parityLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });

        setUpPregnancyStatus();
        setUpEmergency();
        setUpUrgency();

        viewModel.getProblems().observe(getViewLifecycleOwner(), this::showProblems);
    }

    private void setUpPregnancyStatus() {
        PregnancyStatus current = PregnancyStatus.fromKey(draft.pregnancyStatus);
        if (current == PregnancyStatus.ANTENATAL) {
            binding.pregnancyGroup.check(R.id.btn_antenatal);
        } else if (current == PregnancyStatus.IN_LABOUR) {
            binding.pregnancyGroup.check(R.id.btn_in_labour);
        } else if (current == PregnancyStatus.POSTPARTUM) {
            binding.pregnancyGroup.check(R.id.btn_postpartum);
        }
        applyGestationAvailability(current);
        binding.pregnancyGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            int id = group.getCheckedButtonId();
            PregnancyStatus status = null;
            if (id == R.id.btn_antenatal) {
                status = PregnancyStatus.ANTENATAL;
            } else if (id == R.id.btn_in_labour) {
                status = PregnancyStatus.IN_LABOUR;
            } else if (id == R.id.btn_postpartum) {
                status = PregnancyStatus.POSTPARTUM;
            }
            draft.pregnancyStatus = status != null ? status.key : null;
            binding.pregnancyError.setVisibility(View.GONE);
            applyGestationAvailability(status);
            viewModel.onClinicalInputChanged();
        });
    }

    /** Weeks of gestation do not apply once the patient has delivered. */
    private void applyGestationAvailability(@Nullable PregnancyStatus status) {
        boolean applies = status != PregnancyStatus.POSTPARTUM;
        binding.gestationLayout.setEnabled(applies);
        if (!applies && binding.gestation.length() > 0) {
            binding.gestation.setText("");
        }
    }

    private void setUpEmergency() {
        EmergencyType[] types = EmergencyType.values();
        String[] labels = new String[types.length];
        for (int i = 0; i < types.length; i++) {
            labels[i] = getString(Labels.emergency(types[i]));
        }
        binding.emergency.setSimpleItems(labels);
        if (draft.emergencyType != null) {
            binding.emergency.setText(getString(Labels.emergency(EmergencyType.fromKey(draft.emergencyType))), false);
        }
        binding.emergency.setOnItemClickListener((parent, v, position, id) -> {
            draft.emergencyType = types[position].key;
            binding.emergencyLayout.setError(null);
            viewModel.onEmergencyChanged();
        });
    }

    private void setUpUrgency() {
        if (draft.urgency != null) {
            Urgency current = Urgency.fromKey(draft.urgency);
            binding.urgencyGroup.check(current == Urgency.CRITICAL ? R.id.btn_critical
                    : current == Urgency.STABLE ? R.id.btn_stable : R.id.btn_urgent);
            binding.urgencyHint.setText(Labels.urgencyHint(current));
        } else {
            binding.urgencyHint.setText(R.string.urgency_choose_hint);
        }
        binding.urgencyGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            int id = group.getCheckedButtonId();
            Urgency urgency = null;
            if (id == R.id.btn_critical) {
                urgency = Urgency.CRITICAL;
            } else if (id == R.id.btn_urgent) {
                urgency = Urgency.URGENT;
            } else if (id == R.id.btn_stable) {
                urgency = Urgency.STABLE;
            }
            draft.urgency = urgency != null ? urgency.key : null;
            binding.urgencyError.setVisibility(View.GONE);
            binding.urgencyHint.setText(urgency != null
                    ? Labels.urgencyHint(urgency) : R.string.urgency_choose_hint);
        });
    }

    private void showProblems(@NonNull Map<DraftValidator.Field, DraftValidator.Problem> problems) {
        View firstInvalid = null;
        firstInvalid = mark(binding.nameLayout, problems.get(DraftValidator.Field.PATIENT_REFERENCE),
                R.string.error_patient_name, R.string.error_patient_name, firstInvalid);
        firstInvalid = mark(binding.ageLayout, problems.get(DraftValidator.Field.PATIENT_AGE),
                R.string.error_required, R.string.error_age_range, firstInvalid);
        firstInvalid = mark(binding.gestationLayout, problems.get(DraftValidator.Field.GESTATION),
                R.string.error_required, R.string.error_gestation_range, firstInvalid);

        boolean pregnancyMissing = problems.containsKey(DraftValidator.Field.PREGNANCY_STATUS);
        binding.pregnancyError.setVisibility(pregnancyMissing ? View.VISIBLE : View.GONE);
        if (pregnancyMissing && firstInvalid == null) {
            firstInvalid = binding.pregnancyGroup;
        }

        firstInvalid = mark(binding.gravidaLayout, problems.get(DraftValidator.Field.GRAVIDA),
                R.string.error_required, R.string.error_check_value, firstInvalid);
        DraftValidator.Problem parity = problems.get(DraftValidator.Field.PARITY);
        firstInvalid = mark(binding.parityLayout, parity, R.string.error_required,
                parity == DraftValidator.Problem.INCONSISTENT
                        ? R.string.error_parity_gravida : R.string.error_check_value, firstInvalid);
        firstInvalid = mark(binding.emergencyLayout, problems.get(DraftValidator.Field.EMERGENCY_TYPE),
                R.string.error_emergency_type, R.string.error_emergency_type, firstInvalid);

        boolean urgencyMissing = problems.containsKey(DraftValidator.Field.URGENCY);
        binding.urgencyError.setVisibility(urgencyMissing ? View.VISIBLE : View.GONE);
        if (urgencyMissing && firstInvalid == null) {
            firstInvalid = binding.urgencyGroup;
        }

        if (firstInvalid != null) {
            // Bring the first problem into view; do not leave the user hunting for it.
            Views.bringIntoView(firstInvalid);
        }
    }

    @Nullable
    private View mark(@NonNull TextInputLayout layout, @Nullable DraftValidator.Problem problem,
                      int requiredMessage, int invalidMessage, @Nullable View firstInvalid) {
        if (problem == null) {
            layout.setError(null);
            return firstInvalid;
        }
        layout.setError(getString(problem == DraftValidator.Problem.REQUIRED ? requiredMessage : invalidMessage));
        return firstInvalid != null ? firstInvalid : layout;
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
