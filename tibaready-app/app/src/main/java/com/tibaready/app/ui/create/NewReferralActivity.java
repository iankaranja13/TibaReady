package com.tibaready.app.ui.create;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.IntentCompat;
import androidx.core.os.BundleCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.tibaready.app.R;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.databinding.ActivityNewReferralBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.BaseActivity;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.detail.ReferralDetailActivity;

/**
 * Four short steps to send a referral: who the patient is, what is wrong, which facility can
 * take them, and a final check. Also used to re-route a declined referral, which starts at the
 * facility step with everything else carried over, and to check a form that was filled in from
 * speech or a photo, which starts at the first step so every value passes under the nurse's eyes.
 */
public class NewReferralActivity extends BaseActivity {

    private static final String EXTRA_REROUTE_DRAFT = "reroute_draft";
    private static final String EXTRA_PREFILLED_DRAFT = "prefilled_draft";
    private static final String STATE_DRAFT = "draft";
    private static final String STATE_STEP = "step";

    private ActivityNewReferralBinding binding;
    private NewReferralViewModel viewModel;

    @NonNull
    public static Intent newIntent(@NonNull Context context) {
        return new Intent(context, NewReferralActivity.class);
    }

    /** Starts from a declined referral's details, so nothing has to be typed again. */
    @NonNull
    public static Intent newRerouteIntent(@NonNull Context context, @NonNull ReferralDraft draft) {
        return new Intent(context, NewReferralActivity.class).putExtra(EXTRA_REROUTE_DRAFT, draft);
    }

    /** Starts at the first step with whatever was read from speech or a photo, for checking. */
    @NonNull
    public static Intent newPrefilledIntent(@NonNull Context context, @NonNull ReferralDraft draft) {
        return new Intent(context, NewReferralActivity.class).putExtra(EXTRA_PREFILLED_DRAFT, draft);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!ensureSignedIn()) {
            return;
        }
        Profile profile = ServiceLocator.get().sessions.getProfile();
        if (profile == null || !profile.canInitiate()) {
            finish();
            return;
        }
        binding = ActivityNewReferralBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, binding.bottomBar);

        viewModel = new ViewModelProvider(this).get(NewReferralViewModel.class);
        ReferralDraft saved = savedInstanceState == null ? null
                : BundleCompat.getSerializable(savedInstanceState, STATE_DRAFT, ReferralDraft.class);
        ReferralDraft reroute = IntentCompat.getSerializableExtra(getIntent(), EXTRA_REROUTE_DRAFT,
                ReferralDraft.class);
        if (saved != null) {
            viewModel.start(saved, savedInstanceState.getInt(STATE_STEP));
        } else if (reroute != null) {
            viewModel.start(reroute, NewReferralViewModel.STEP_FACILITY);
        } else {
            viewModel.start(IntentCompat.getSerializableExtra(getIntent(), EXTRA_PREFILLED_DRAFT,
                    ReferralDraft.class), NewReferralViewModel.STEP_PATIENT);
        }
        showCaptureBanner(viewModel.getDraft());

        binding.toolbar.setTitle(viewModel.isReroute() ? R.string.reroute_title : R.string.new_referral_title);
        binding.toolbar.setNavigationOnClickListener(v -> confirmLeave());
        binding.next.setOnClickListener(v -> viewModel.next());
        binding.back.setOnClickListener(v -> viewModel.back());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!viewModel.back()) {
                    confirmLeave();
                }
            }
        });

        viewModel.getStep().observe(this, this::showStep);
        viewModel.isSending().observe(this, sending -> {
            boolean working = Boolean.TRUE.equals(sending);
            binding.next.setEnabled(!working);
            binding.back.setEnabled(!working);
            binding.stepProgress.setIndeterminate(working);
            if (!working) {
                Integer step = viewModel.getStep().getValue();
                binding.stepProgress.setProgressCompat((step == null ? 0 : step) + 1, false);
            }
        });
        viewModel.getCreated().observe(this, event -> {
            Referral referral = event.consume();
            if (referral != null && referral.id != null) {
                // A re-route was started from the referral's own screen, which is still underneath
                // and re-reads itself when it comes back into view.
                if (!viewModel.isReroute()) {
                    startActivity(ReferralDetailActivity.newIntent(this, referral.id));
                }
                finish();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (viewModel != null) {
            Integer step = viewModel.getStep().getValue();
            outState.putSerializable(STATE_DRAFT, viewModel.getDraft());
            outState.putInt(STATE_STEP, step == null ? 0 : step);
        }
    }

    private void showStep(int step) {
        binding.stepLabel.setText(getString(R.string.new_referral_step, step + 1,
                NewReferralViewModel.STEP_COUNT, getString(stepName(step))));
        if (!Boolean.TRUE.equals(viewModel.isSending().getValue())) {
            binding.stepProgress.setProgressCompat(step + 1, true);
        }
        boolean last = step == NewReferralViewModel.STEP_REVIEW;
        int asking = viewModel.getDraft().receivingFacilityIds.size();
        binding.next.setText(!last ? getString(R.string.action_next) : asking > 1
                ? getString(R.string.action_send_to_several, asking) : getString(R.string.action_send_referral));
        binding.next.setIconResource(last ? R.drawable.ic_send : 0);
        int first = viewModel.isReroute() ? NewReferralViewModel.STEP_FACILITY : NewReferralViewModel.STEP_PATIENT;
        binding.back.setVisibility(step <= first ? View.INVISIBLE : View.VISIBLE);

        String tag = "step_" + step;
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) {
            return;
        }
        hideKeyboard();
        Fragment fragment;
        switch (step) {
            case NewReferralViewModel.STEP_CLINICAL:
                fragment = new ClinicalStepFragment();
                break;
            case NewReferralViewModel.STEP_FACILITY:
                fragment = new FacilityStepFragment();
                break;
            case NewReferralViewModel.STEP_REVIEW:
                fragment = new ReviewStepFragment();
                break;
            default:
                fragment = new PatientStepFragment();
                break;
        }
        getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.step_container, fragment, tag)
                .commit();
    }

    /** Says where the filled-in values came from, for as long as the form is open. */
    private void showCaptureBanner(@NonNull ReferralDraft draft) {
        if (draft.captureSource == null) {
            binding.captureBanner.setVisibility(View.GONE);
            return;
        }
        boolean photo = ReferralDraft.CAPTURE_PHOTO.equals(draft.captureSource);
        int message;
        if (draft.captureUnread) {
            message = R.string.capture_banner_unread;
        } else if (draft.captureDemo) {
            message = photo ? R.string.capture_banner_photo_demo : R.string.capture_banner_speech_demo;
        } else {
            message = photo ? R.string.capture_banner_photo : R.string.capture_banner_speech;
        }
        binding.captureBanner.setText(message);
        binding.captureBanner.setVisibility(View.VISIBLE);
    }

    @StringRes
    private static int stepName(int step) {
        switch (step) {
            case NewReferralViewModel.STEP_CLINICAL:
                return R.string.step_clinical;
            case NewReferralViewModel.STEP_FACILITY:
                return R.string.step_facility;
            case NewReferralViewModel.STEP_REVIEW:
                return R.string.step_review;
            default:
                return R.string.step_patient;
        }
    }

    private void confirmLeave() {
        if (Boolean.TRUE.equals(viewModel.isSending().getValue())) {
            return;
        }
        if (!viewModel.hasContent()) {
            finish();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.discard_title)
                .setMessage(viewModel.isReroute() ? R.string.discard_message_reroute : R.string.discard_message)
                .setNegativeButton(R.string.discard_keep, null)
                .setPositiveButton(R.string.discard_confirm, (dialog, which) -> finish())
                .show();
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (focused != null && keyboard != null) {
            keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            focused.clearFocus();
        }
    }
}
