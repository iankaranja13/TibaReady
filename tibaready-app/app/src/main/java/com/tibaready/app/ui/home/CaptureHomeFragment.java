package com.tibaready.app.ui.home;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.tibaready.app.databinding.FragmentCaptureHomeBinding;
import com.tibaready.app.ui.capture.ScanActivity;
import com.tibaready.app.ui.capture.SpeakActivity;
import com.tibaready.app.ui.create.NewReferralActivity;

/**
 * The first screen for referring staff: three large ways to start a referral and nothing else.
 * Speak and Scan fill the form in for checking; Enter opens it blank. Referrals already sent
 * live under their own tab.
 */
public class CaptureHomeFragment extends Fragment {

    private FragmentCaptureHomeBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentCaptureHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        binding.speak.setOnClickListener(v -> startActivity(SpeakActivity.newIntent(requireContext())));
        binding.scan.setOnClickListener(v -> startActivity(ScanActivity.newIntent(requireContext())));
        binding.enter.setOnClickListener(v -> startActivity(NewReferralActivity.newIntent(requireContext())));
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
