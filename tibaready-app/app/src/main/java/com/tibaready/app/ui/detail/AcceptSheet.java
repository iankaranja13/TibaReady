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
import com.tibaready.app.R;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.databinding.SheetAcceptBinding;
import com.tibaready.app.ui.common.Labels;

/**
 * Confirms acceptance. Accepting is a commitment the referring facility will act on by putting
 * the patient in a vehicle, so the sheet states plainly what is being agreed to.
 */
public class AcceptSheet extends BottomSheetDialogFragment {

    private SheetAcceptBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetAcceptBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ReferralDetailViewModel viewModel =
                new ViewModelProvider(requireActivity()).get(ReferralDetailViewModel.class);
        Referral referral = viewModel.getReferral();
        if (referral == null) {
            dismissAllowingStateLoss();
            return;
        }
        if (getDialog() instanceof BottomSheetDialog) {
            BottomSheetBehavior<?> behavior = ((BottomSheetDialog) getDialog()).getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }

        String from = referral.referringFacilityName != null
                ? referral.referringFacilityName : getString(R.string.facility_unknown);
        String mine = referral.receivingFacilityName != null
                ? referral.receivingFacilityName : getString(R.string.facility_unknown);
        binding.summary.setText(getString(R.string.accept_summary,
                getString(Labels.emergency(referral.emergency())),
                getString(R.string.format_patient_reference, referral.patientReference),
                from));
        binding.commitment.setText(getString(R.string.accept_commitment, mine));

        binding.cancel.setOnClickListener(v -> dismiss());
        binding.confirm.setOnClickListener(v -> {
            CharSequence note = binding.note.getText();
            String text = note == null ? "" : note.toString().trim();
            viewModel.accept(text.isEmpty() ? null : text);
            dismiss();
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
