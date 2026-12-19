package com.tibaready.app.ui.create;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;
import com.tibaready.app.R;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.databinding.FragmentStepClinicalBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.DraftValidator;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Inputs;
import com.tibaready.app.ui.common.StructuredNoteBinder;
import com.tibaready.app.ui.common.Views;

import java.util.Map;

/**
 * Step 2: vital signs and the clinician's own notes, with the option of having the notes
 * organised into a structured handover summary.
 *
 * <p>The summary is a convenience for the reader, never a replacement for the author: it is
 * shown for checking first, attached only when the author says so, sent alongside the original
 * notes, and dropped automatically if the notes change after it was written.
 */
public class ClinicalStepFragment extends Fragment {

    private FragmentStepClinicalBinding binding;
    private NewReferralViewModel viewModel;
    private ReferralDraft draft;
    private boolean demoMode;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStepClinicalBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(NewReferralViewModel.class);
        draft = viewModel.getDraft();
        demoMode = ServiceLocator.get().demoMode;

        binding.systolic.setText(Inputs.text(draft.bpSystolic));
        binding.diastolic.setText(Inputs.text(draft.bpDiastolic));
        binding.pulse.setText(Inputs.text(draft.pulse));
        binding.resp.setText(Inputs.text(draft.respRate));
        binding.temperature.setText(Inputs.text(draft.temperature));
        binding.spo2.setText(Inputs.text(draft.spo2));
        binding.notes.setText(draft.clinicalNotes);

        Inputs.onChange(binding.systolic, text -> {
            draft.bpSystolic = Inputs.parseInt(text);
            binding.systolicLayout.setError(null);
            binding.diastolicLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.diastolic, text -> {
            draft.bpDiastolic = Inputs.parseInt(text);
            binding.systolicLayout.setError(null);
            binding.diastolicLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.pulse, text -> {
            draft.pulse = Inputs.parseInt(text);
            binding.pulseLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.resp, text -> {
            draft.respRate = Inputs.parseInt(text);
            binding.respLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.temperature, text -> {
            draft.temperature = Inputs.parseDecimal(text);
            binding.temperatureLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.spo2, text -> {
            draft.spo2 = Inputs.parseInt(text);
            binding.spo2Layout.setError(null);
            viewModel.onClinicalInputChanged();
        });
        Inputs.onChange(binding.notes, text -> {
            draft.clinicalNotes = text;
            binding.notesLayout.setError(null);
            viewModel.onClinicalInputChanged();
        });

        binding.interventions.setText(draft.interventions);
        Inputs.onChange(binding.interventions, text -> draft.interventions = text);

        binding.language.check(NoteStructurer.LANGUAGE_KISWAHILI.equals(draft.noteLanguage)
                ? R.id.language_sw : R.id.language_en);
        binding.language.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                viewModel.setNoteLanguage(checkedId == R.id.language_sw
                        ? NoteStructurer.LANGUAGE_KISWAHILI : NoteStructurer.LANGUAGE_ENGLISH);
            }
        });

        binding.structure.setOnClickListener(v -> {
            showMessage(null);
            viewModel.structureNotes();
        });
        binding.attachNote.setOnClickListener(v -> viewModel.attachNote());
        binding.discardNote.setOnClickListener(v -> viewModel.discardNote());
        showMessage(null);

        viewModel.isStructuring().observe(getViewLifecycleOwner(), structuring -> {
            boolean working = Boolean.TRUE.equals(structuring);
            binding.structuring.setVisibility(working ? View.VISIBLE : View.GONE);
            binding.structure.setVisibility(working ? View.GONE : View.VISIBLE);
        });
        viewModel.getStructureError().observe(getViewLifecycleOwner(), event -> {
            AppError error = event.consume();
            if (error != null) {
                showMessage(getString(R.string.notes_structure_failed, ErrorText.of(requireContext(), error)));
            }
        });
        viewModel.getNoteUi().observe(getViewLifecycleOwner(), this::showNote);
        viewModel.getProblems().observe(getViewLifecycleOwner(), this::showProblems);
    }

    /** Shows an error under the button, or the standing explanation of what the button does. */
    private void showMessage(@Nullable String error) {
        if (error != null) {
            binding.structureMessage.setText(error);
            binding.structureMessage.setTextColor(MaterialColors.getColor(binding.structureMessage,
                    androidx.appcompat.R.attr.colorError));
        } else {
            binding.structureMessage.setText(demoMode ? R.string.notes_structure_about_demo
                    : R.string.notes_structure_about);
            binding.structureMessage.setTextColor(MaterialColors.getColor(binding.structureMessage,
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
        }
    }

    private void showNote(@NonNull NewReferralViewModel.NoteUi ui) {
        if (ui.note == null) {
            binding.noteCard.setVisibility(View.GONE);
            binding.structure.setText(R.string.notes_structure);
            return;
        }
        boolean firstShow = binding.noteCard.getVisibility() != View.VISIBLE;
        binding.noteCard.setVisibility(View.VISIBLE);
        binding.structure.setText(R.string.notes_structure_again);
        // The author sees what the notes leave out, so they can add it before sending.
        StructuredNoteBinder.bind(binding.structured, ui.note, true);

        if (ui.stale) {
            binding.noteStatus.setText(R.string.notes_summary_stale);
            binding.noteStatus.setTextColor(MaterialColors.getColor(binding.noteStatus,
                    androidx.appcompat.R.attr.colorError));
        } else {
            binding.noteStatus.setText(ui.attached ? R.string.notes_summary_attached : R.string.notes_summary_check);
            binding.noteStatus.setTextColor(MaterialColors.getColor(binding.noteStatus,
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
        }
        binding.attachNote.setVisibility(ui.attached && !ui.stale ? View.GONE : View.VISIBLE);
        binding.attachNote.setEnabled(!ui.stale);
        binding.discardNote.setText(ui.attached && !ui.stale ? R.string.notes_remove : R.string.notes_discard);

        if (firstShow) {
            Views.bringIntoView(binding.noteCard);
        }
    }

    private void showProblems(@NonNull Map<DraftValidator.Field, DraftValidator.Problem> problems) {
        View firstInvalid = null;
        DraftValidator.Problem bp = problems.get(DraftValidator.Field.BLOOD_PRESSURE);
        if (bp != null) {
            String message = getString(bp == DraftValidator.Problem.INCONSISTENT
                    ? R.string.error_bp_pair : R.string.error_check_reading);
            binding.systolicLayout.setError(message);
            // The second field is marked too, without repeating the sentence.
            binding.diastolicLayout.setError(" ");
            firstInvalid = binding.systolicLayout;
        } else {
            binding.systolicLayout.setError(null);
            binding.diastolicLayout.setError(null);
        }
        firstInvalid = mark(binding.pulseLayout, problems.get(DraftValidator.Field.PULSE), firstInvalid);
        firstInvalid = mark(binding.respLayout, problems.get(DraftValidator.Field.RESP_RATE), firstInvalid);
        firstInvalid = mark(binding.temperatureLayout, problems.get(DraftValidator.Field.TEMPERATURE), firstInvalid);
        firstInvalid = mark(binding.spo2Layout, problems.get(DraftValidator.Field.SPO2), firstInvalid);

        DraftValidator.Problem notes = problems.get(DraftValidator.Field.NOTES);
        if (notes != null) {
            binding.notesLayout.setError(getString(notes == DraftValidator.Problem.REQUIRED
                    ? R.string.error_notes_required : R.string.error_notes_too_long));
            if (firstInvalid == null) {
                firstInvalid = binding.notesLayout;
            }
        } else {
            binding.notesLayout.setError(null);
        }

        if (firstInvalid != null) {
            Views.bringIntoView(firstInvalid);
        }
    }

    @Nullable
    private View mark(@NonNull TextInputLayout layout, @Nullable DraftValidator.Problem problem,
                      @Nullable View firstInvalid) {
        if (problem == null) {
            layout.setError(null);
            return firstInvalid;
        }
        layout.setError(getString(R.string.error_check_reading));
        return firstInvalid != null ? firstInvalid : layout;
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
