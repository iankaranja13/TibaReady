package com.tibaready.app.ui.profile;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.tibaready.app.BuildConfig;
import com.tibaready.app.R;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.databinding.FragmentProfileBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.Formatters;
import com.tibaready.app.ui.common.Labels;

/** Who is signed in, for which facility and in which role, and the way out. */
public class ProfileFragment extends Fragment {

    private FragmentProfileBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ServiceLocator services = ServiceLocator.get();
        Profile profile = services.sessions.getProfile();
        if (profile == null) {
            return;
        }
        binding.initials.setText(Formatters.initials(profile.fullName));
        binding.name.setText(profile.fullName);
        setOrHide(binding.job, profile.designation);
        setOrHide(binding.email, profile.email);

        Facility home = profile.homeFacility;
        binding.facilityName.setText(home != null ? home.name : profile.facilityName);
        if (home != null) {
            binding.facilityMeta.setText(Formatters.facilityMeta(requireContext(), home.level, home.subCounty));
        }

        binding.role.setText(Labels.role(requireContext(), profile.role));
        binding.roleDescription.setText(roleDescription(profile));

        binding.version.setText(getString(services.demoMode ? R.string.profile_version_demo : R.string.profile_version,
                BuildConfig.VERSION_NAME));

        binding.signOut.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.sign_out_title)
                .setMessage(R.string.sign_out_message)
                .setNegativeButton(R.string.action_not_now, null)
                .setPositiveButton(R.string.profile_sign_out, (dialog, which) -> {
                    binding.signOut.setEnabled(false);
                    // The session listener on the activity takes the user to the login screen.
                    services.auth.signOut(result -> {
                    });
                })
                .show());
    }

    /** What this person can do in the app, in a sentence. The backend enforces it regardless. */
    @NonNull
    private String roleDescription(@NonNull Profile profile) {
        StringBuilder text = new StringBuilder();
        if (profile.canInitiate()) {
            text.append(getString(R.string.role_can_refer));
        }
        if (profile.canReceive()) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(getString(profile.canDecide() ? R.string.role_can_decide : R.string.role_can_view_incoming));
        }
        if (text.length() == 0) {
            text.append(getString(R.string.role_facility_inactive));
        }
        return text.toString();
    }

    private static void setOrHide(@NonNull android.widget.TextView view, @Nullable String value) {
        boolean empty = value == null || value.trim().isEmpty();
        view.setVisibility(empty ? View.GONE : View.VISIBLE);
        view.setText(empty ? null : value);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
