package com.tibaready.app.ui.detail;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.tibaready.app.R;
import com.tibaready.app.data.model.DeclineReason;
import com.tibaready.app.databinding.SheetDeclineBinding;
import com.tibaready.app.ui.common.Labels;

/**
 * Declines a request with a reason, as a category and in the clinician's own words. The reason
 * is what lets the referring nurse pick the next facility well (no point trying another hospital
 * without blood if blood was the problem).
 */
public class DeclineSheet extends BottomSheetDialogFragment {

    private static final String STATE_REASON = "reason";
    private static final int MIN_REASON_LENGTH = 3;

    private SheetDeclineBinding binding;
    @Nullable private DeclineReason selected;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetDeclineBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ReferralDetailViewModel viewModel =
                new ViewModelProvider(requireActivity()).get(ReferralDetailViewModel.class);
        if (getDialog() instanceof BottomSheetDialog) {
            BottomSheetBehavior<?> behavior = ((BottomSheetDialog) getDialog()).getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
        if (savedInstanceState != null && savedInstanceState.getString(STATE_REASON) != null) {
            selected = DeclineReason.fromKey(savedInstanceState.getString(STATE_REASON));
        }

        for (DeclineReason reason : DeclineReason.values()) {
            Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_choice, binding.reasons, false);
            chip.setId(View.generateViewId());
            chip.setText(Labels.declineReason(reason));
            chip.setChecked(reason == selected);
            chip.setOnClickListener(v -> {
                selected = chip.isChecked() ? reason : null;
                binding.error.setVisibility(View.GONE);
            });
            binding.reasons.addView(chip);
        }

        binding.cancel.setOnClickListener(v -> dismiss());
        binding.confirm.setOnClickListener(v -> {
            CharSequence note = binding.note.getText();
            String text = note == null ? "" : note.toString().trim();
            if (selected == null) {
                showError(R.string.decline_error_reason);
                return;
            }
            // The backend requires the reason in words for every decline, not only for "Other".
            if (text.length() < MIN_REASON_LENGTH) {
                showError(R.string.decline_error_note);
                return;
            }
            viewModel.decline(selected.key, text);
            dismiss();
        });
    }

    private void showError(int message) {
        binding.error.setText(message);
        binding.error.setVisibility(View.VISIBLE);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_REASON, selected != null ? selected.key : null);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
