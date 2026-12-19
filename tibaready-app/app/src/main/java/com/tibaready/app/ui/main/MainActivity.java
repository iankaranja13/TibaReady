package com.tibaready.app.ui.main;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Menu;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.databinding.ActivityMainBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.BaseActivity;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.NetworkMonitor;
import com.tibaready.app.ui.facilities.ReadinessFragment;
import com.tibaready.app.ui.facilities.FacilityDirectoryFragment;
import com.tibaready.app.ui.home.CaptureHomeFragment;
import com.tibaready.app.ui.profile.ProfileFragment;
import com.tibaready.app.ui.referrals.ReferralListFragment;

/**
 * Home for facility staff. The tabs follow what the facility does: one that sends referrals gets
 * the three ways to begin one and a facility directory; one that receives them gets its own
 * readiness to keep current. Both see their referrals.
 */
public class MainActivity extends BaseActivity {

    private static final String STATE_ASKED_NOTIFICATIONS = "asked_notifications";

    private ActivityMainBinding binding;
    private boolean askedForNotifications;

    private final ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                // Alerts are a convenience on top of the in-app list; nothing to do if declined.
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!ensureSignedIn()) {
            return;
        }
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, binding.bottomNav);

        ServiceLocator services = ServiceLocator.get();
        Profile profile = services.sessions.getProfile();
        if (profile == null) {
            return;
        }
        boolean sends = profile.canInitiate();
        boolean receives = profile.canReceive();

        binding.facilityName.setText(profile.homeFacility != null ? profile.homeFacility.name : profile.facilityName);
        binding.userLine.setText(getString(R.string.main_user_line,
                Labels.role(this, profile.role), profile.fullName));
        binding.demoBanner.setVisibility(services.demoMode ? View.VISIBLE : View.GONE);

        // The tabs follow what the facility does: it may send referrals, receive them, or both.
        binding.bottomNav.inflateMenu(R.menu.nav_main);
        Menu menu = binding.bottomNav.getMenu();
        menu.findItem(R.id.nav_home).setVisible(sends);
        menu.findItem(R.id.nav_facilities).setVisible(sends);
        // Readiness is what referring facilities are matched against, so it only concerns a facility
        // that receives referrals.
        menu.findItem(R.id.nav_readiness).setVisible(receives);
        binding.bottomNav.setOnItemSelectedListener(item -> {
            showTab(item.getItemId());
            return true;
        });

        if (savedInstanceState == null) {
            // A facility that receives lands on what is waiting for an answer; one that only
            // sends lands on the three ways to start a referral.
            int first = receives || !sends ? R.id.nav_referrals : R.id.nav_home;
            binding.bottomNav.setSelectedItemId(first);
            showTab(first);
        } else {
            askedForNotifications = savedInstanceState.getBoolean(STATE_ASKED_NOTIFICATIONS);
        }

        new NetworkMonitor(this).observe(this, online ->
                binding.offlineBanner.setVisibility(Boolean.FALSE.equals(online) ? View.VISIBLE : View.GONE));

        askForNotificationPermission();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_ASKED_NOTIFICATIONS, askedForNotifications);
    }

    private void showTab(int itemId) {
        String tag = String.valueOf(itemId);
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) {
            return; // Already showing (reselected, or restored after rotation).
        }
        Fragment fragment;
        if (itemId == R.id.nav_home) {
            fragment = new CaptureHomeFragment();
        } else if (itemId == R.id.nav_facilities) {
            fragment = new FacilityDirectoryFragment();
        } else if (itemId == R.id.nav_readiness) {
            fragment = new ReadinessFragment();
        } else if (itemId == R.id.nav_profile) {
            fragment = new ProfileFragment();
        } else {
            fragment = new ReferralListFragment();
        }
        getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.container, fragment, tag)
                .commit();
    }

    private void askForNotificationPermission() {
        if (askedForNotifications || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        askedForNotifications = true;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }
}
