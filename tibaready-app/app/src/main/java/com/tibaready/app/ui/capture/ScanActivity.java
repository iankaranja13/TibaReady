package com.tibaready.app.ui.capture;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.lifecycle.ViewModelProvider;

import com.tibaready.app.BuildConfig;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.databinding.ActivityScanBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.BaseActivity;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.create.NewReferralActivity;

import java.io.File;

/**
 * Photographs a written referral note and opens the form filled in from it. The camera opens
 * straight away; this screen itself is only seen while the photo is being read, or if it could
 * not be.
 *
 * <p>The phone's own camera app takes the picture, so the app needs no camera permission. The
 * photo goes into the app's private cache and is deleted as soon as it has been encoded.
 */
public class ScanActivity extends BaseActivity {

    private static final String STATE_CAMERA_OPENED = "camera_opened";
    private static final String CAPTURE_DIR = "capture";
    private static final String CAPTURE_FILE = "writeup.jpg";

    private ActivityScanBinding binding;
    private CaptureViewModel viewModel;
    private boolean cameraOpened;
    private boolean noCamera;

    private final ActivityResultLauncher<Uri> camera =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), taken -> {
                File photo = photoFile();
                if (Boolean.TRUE.equals(taken) && photo.length() > 0) {
                    viewModel.extractFromPhoto(photo);
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    photo.delete();
                    if (viewModel.getPhotoError().getValue() == null) {
                        finish(); // Backed out of the camera without a picture.
                    }
                }
            });

    @NonNull
    public static Intent newIntent(@NonNull Context context) {
        return new Intent(context, ScanActivity.class);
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
        binding = ActivityScanBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, null);
        viewModel = new ViewModelProvider(this).get(CaptureViewModel.class);
        cameraOpened = savedInstanceState != null && savedInstanceState.getBoolean(STATE_CAMERA_OPENED);

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.retake.setOnClickListener(v -> openCamera());
        binding.manual.setOnClickListener(v -> {
            startActivity(NewReferralActivity.newIntent(this));
            finish();
        });

        viewModel.isWorking().observe(this, working -> render());
        viewModel.getPhotoError().observe(this, error -> render());
        viewModel.getReady().observe(this, event -> {
            ReferralDraft draft = event.consume();
            if (draft != null) {
                startActivity(NewReferralActivity.newPrefilledIntent(this, draft));
                finish();
            }
        });

        if (!cameraOpened) {
            openCamera();
        }
        render();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CAMERA_OPENED, cameraOpened);
    }

    private void openCamera() {
        File photo = photoFile();
        File directory = photo.getParentFile();
        if (directory != null && !directory.exists() && !directory.mkdirs()) {
            noCamera = true;
            render();
            return;
        }
        cameraOpened = true;
        try {
            camera.launch(FileProvider.getUriForFile(this, BuildConfig.APPLICATION_ID + ".files", photo));
        } catch (ActivityNotFoundException e) {
            noCamera = true;
            render();
        }
    }

    @NonNull
    private File photoFile() {
        return new File(new File(getCacheDir(), CAPTURE_DIR), CAPTURE_FILE);
    }

    private void render() {
        boolean working = Boolean.TRUE.equals(viewModel.isWorking().getValue());
        AppError error = viewModel.getPhotoError().getValue();
        boolean failed = !working && (error != null || noCamera);

        binding.progress.setVisibility(working ? View.VISIBLE : View.GONE);
        binding.icon.setVisibility(failed ? View.VISIBLE : View.GONE);
        binding.retake.setVisibility(failed && !noCamera ? View.VISIBLE : View.GONE);
        binding.manual.setVisibility(failed ? View.VISIBLE : View.GONE);
        binding.about.setVisibility(working ? View.VISIBLE : View.GONE);
        binding.about.setText(ServiceLocator.get().demoMode ? R.string.scan_about_demo : R.string.scan_about);

        if (noCamera) {
            binding.title.setText(R.string.scan_no_camera_title);
            binding.message.setText(R.string.scan_no_camera_message);
        } else if (failed) {
            binding.title.setText(R.string.scan_failed_title);
            binding.message.setText(error.getKind() == AppError.Kind.VALIDATION && error.getDetail() == null
                    ? getString(R.string.scan_failed_unreadable)
                    : getString(R.string.scan_failed_message, ErrorText.of(this, error)));
        } else {
            binding.title.setText(working ? R.string.scan_working_title : R.string.scan_waiting_title);
            binding.message.setText(working ? getString(R.string.scan_working_message) : "");
        }
    }
}
