package com.tibaready.app.ui.capture;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.WindowManager;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.databinding.ActivitySpeakBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.DraftPrefill;
import com.tibaready.app.ui.common.BaseActivity;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.create.NewReferralActivity;

import java.util.ArrayList;

/**
 * The nurse talks; the referral form fills in. Listening starts by itself and carries on across
 * pauses, so the only touch needed is the one large button at the end.
 *
 * <p>The phone's own speech recogniser turns the audio into words (on the device where the phone
 * supports it). Only those words go to the extraction service, which sorts them into form fields.
 * The form then opens for checking; nothing is sent from this screen.
 */
public class SpeakActivity extends BaseActivity {

    private static final String STATE_ASKED_PERMISSION = "asked_permission";
    /** Rounds of silence in a row before listening pauses itself rather than beep indefinitely. */
    private static final int MAX_SILENT_ROUNDS = 4;
    private static final long RETRY_DELAY_MS = 350;

    private ActivitySpeakBinding binding;
    private CaptureViewModel viewModel;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Nullable private SpeechRecognizer recognizer;
    private boolean onDevice;
    /** The screen is meant to be listening, whether or not a recognition round is running this instant. */
    private boolean listening;
    private boolean unavailable;
    private boolean askedPermission;
    private int silentRounds;
    private int busyRetries;
    @NonNull private String partial = "";

    private final ActivityResultLauncher<String> microphonePermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    startListening();
                } else {
                    showUnavailable(R.string.speak_permission_denied);
                }
            });

    @NonNull
    public static Intent newIntent(@NonNull Context context) {
        return new Intent(context, SpeakActivity.class);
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
        binding = ActivitySpeakBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, binding.bottomBar);
        viewModel = new ViewModelProvider(this).get(CaptureViewModel.class);
        askedPermission = savedInstanceState != null && savedInstanceState.getBoolean(STATE_ASKED_PERMISSION);

        binding.about.setText(ServiceLocator.get().demoMode ? R.string.speak_about_demo : R.string.speak_about);
        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.mic.setOnClickListener(v -> {
            if (listening) {
                pause(R.string.speak_paused);
            } else {
                startListening();
            }
        });
        binding.done.setOnClickListener(v -> {
            stopRound();
            viewModel.extractFromSpeech();
        });
        binding.secondary.setOnClickListener(v -> {
            if (unavailable) {
                openForm(viewModel.getTranscript().isEmpty() ? null
                        : DraftPrefill.fromTranscriptOnly(viewModel.getTranscript()));
            } else {
                stopRound();
                viewModel.clearTranscript();
                startListening();
            }
        });

        viewModel.isWorking().observe(this, working -> render());
        viewModel.getReady().observe(this, event -> {
            ReferralDraft draft = event.consume();
            if (draft != null) {
                openForm(draft);
            }
        });
        render();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Also retried after "unavailable": the nurse may have just allowed the microphone in settings.
        if (binding != null && !isWorking()) {
            startListening();
        }
    }

    @Override
    protected void onStop() {
        if (binding != null && listening) {
            pause(R.string.speak_paused);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_ASKED_PERMISSION, askedPermission);
    }

    // ---------------------------------------------------------------- listening

    private void startListening() {
        if (isWorking()) {
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showUnavailable(R.string.speak_unavailable);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            if (askedPermission) {
                showUnavailable(R.string.speak_permission_denied);
            } else {
                askedPermission = true;
                microphonePermission.launch(Manifest.permission.RECORD_AUDIO);
            }
            return;
        }
        unavailable = false;
        listening = true;
        silentRounds = 0;
        busyRetries = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startRound();
        render();
    }

    /** One utterance. The recogniser stops at each pause in speech, so rounds are chained. */
    private void startRound() {
        if (!listening || isFinishing()) {
            return;
        }
        if (recognizer == null) {
            // Audio stays on the phone when the phone can recognise speech itself.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                onDevice = true;
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            } else {
                onDevice = false;
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            }
            recognizer.setRecognitionListener(listener);
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        recognizer.startListening(intent);
    }

    /** Ends the current round, keeping words that were heard but not yet confirmed. */
    private void stopRound() {
        listening = false;
        handler.removeCallbacksAndMessages(null);
        commitPartial();
        if (recognizer != null) {
            recognizer.cancel();
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void pause(@StringRes int reason) {
        stopRound();
        render();
        binding.status.setText(reason);
    }

    private void commitPartial() {
        viewModel.appendTranscript(partial);
        partial = "";
    }

    private void showUnavailable(@StringRes int reason) {
        stopRound();
        unavailable = true;
        render();
        binding.status.setText(reason);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override
        public void onResults(Bundle results) {
            partial = "";
            String heard = best(results);
            viewModel.appendTranscript(heard);
            silentRounds = heard.isEmpty() ? silentRounds + 1 : 0;
            busyRetries = 0;
            render();
            continueOrPause();
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            String heard = best(partialResults);
            if (!heard.isEmpty()) {
                partial = heard;
                render();
            }
        }

        @Override
        public void onError(int error) {
            if (!listening) {
                return; // The round was cancelled on purpose.
            }
            commitPartial();
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    silentRounds++;
                    render();
                    continueOrPause();
                    break;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                case SpeechRecognizer.ERROR_CLIENT:
                    if (++busyRetries <= 3) {
                        handler.postDelayed(SpeakActivity.this::startRound, RETRY_DELAY_MS);
                    } else {
                        pause(R.string.speak_error_generic);
                    }
                    break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    showUnavailable(R.string.speak_permission_denied);
                    break;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                case SpeechRecognizer.ERROR_SERVER:
                    pause(R.string.speak_error_network);
                    break;
                default:
                    if (onDevice) {
                        // The on-device recogniser lacks this language or model; use the phone's default one.
                        recognizer.destroy();
                        recognizer = SpeechRecognizer.createSpeechRecognizer(SpeakActivity.this);
                        recognizer.setRecognitionListener(this);
                        onDevice = false;
                        handler.postDelayed(SpeakActivity.this::startRound, RETRY_DELAY_MS);
                    } else {
                        pause(R.string.speak_error_generic);
                    }
                    break;
            }
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    };

    private void continueOrPause() {
        if (!listening) {
            return;
        }
        if (silentRounds >= MAX_SILENT_ROUNDS) {
            pause(R.string.speak_paused_silence);
        } else {
            startRound();
        }
    }

    @NonNull
    private static String best(@Nullable Bundle results) {
        ArrayList<String> candidates = results == null ? null
                : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return candidates == null || candidates.isEmpty() || candidates.get(0) == null
                ? "" : candidates.get(0).trim();
    }

    // ---------------------------------------------------------------- screen

    private boolean isWorking() {
        return Boolean.TRUE.equals(viewModel.isWorking().getValue());
    }

    private void render() {
        boolean working = isWorking();
        String heard = viewModel.getTranscript();
        String shown = partial.isEmpty() ? heard : heard.isEmpty() ? partial : heard + ' ' + partial;
        boolean hasWords = !shown.isEmpty();

        binding.transcript.setText(shown);
        binding.transcript.setVisibility(hasWords ? View.VISIBLE : View.GONE);
        binding.prompt.setVisibility(hasWords || unavailable ? View.GONE : View.VISIBLE);
        if (hasWords) {
            binding.scroll.post(() -> binding.scroll.fullScroll(View.FOCUS_DOWN));
        }

        binding.working.setVisibility(working ? View.VISIBLE : View.GONE);
        binding.mic.setEnabled(!working && !unavailable);
        binding.mic.setIconResource(listening ? R.drawable.ic_mic : R.drawable.ic_mic_off);
        binding.mic.setContentDescription(getString(listening ? R.string.speak_pause : R.string.speak_resume));
        if (working) {
            binding.status.setText(R.string.speak_working);
        } else if (listening) {
            binding.status.setText(R.string.speak_listening);
        }

        binding.done.setVisibility(unavailable ? View.GONE : View.VISIBLE);
        binding.done.setEnabled(hasWords && !working);
        binding.secondary.setText(unavailable ? R.string.capture_enter_by_hand : R.string.speak_start_again);
        binding.secondary.setEnabled(!working && (unavailable || hasWords));
    }

    private void openForm(@Nullable ReferralDraft draft) {
        startActivity(draft == null ? NewReferralActivity.newIntent(this)
                : NewReferralActivity.newPrefilledIntent(this, draft));
        finish();
    }
}
