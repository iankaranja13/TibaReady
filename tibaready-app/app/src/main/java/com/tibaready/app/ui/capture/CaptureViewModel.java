package com.tibaready.app.ui.capture;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.CaptureRequest;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.DraftPrefill;
import com.tibaready.app.ui.common.Event;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Turns what the nurse said or photographed into a draft for the referral form. Holds the words
 * heard so far, so a rotation or a phone call does not lose them.
 */
public class CaptureViewModel extends ViewModel {

    private final ServiceLocator services = ServiceLocator.get();
    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final StringBuilder transcript = new StringBuilder();
    private final MutableLiveData<Boolean> working = new MutableLiveData<>(false);
    private final MutableLiveData<Event<ReferralDraft>> ready = new MutableLiveData<>();
    private final MutableLiveData<AppError> photoError = new MutableLiveData<>();
    private boolean cleared;

    public LiveData<Boolean> isWorking() {
        return working;
    }

    /** A draft to open in the form. Fires once per capture. */
    public LiveData<Event<ReferralDraft>> getReady() {
        return ready;
    }

    /** Why the last photo could not be read, or null. Stays until another photo is tried. */
    public LiveData<AppError> getPhotoError() {
        return photoError;
    }

    @NonNull
    public String getTranscript() {
        return transcript.toString();
    }

    public void appendTranscript(@Nullable String heard) {
        String text = heard == null ? "" : heard.trim();
        if (text.isEmpty()) {
            return;
        }
        if (transcript.length() > 0) {
            transcript.append(' ');
        }
        transcript.append(text);
    }

    public void clearTranscript() {
        transcript.setLength(0);
    }

    /**
     * Always ends with a draft: if the fields cannot be read, the nurse's words are still carried
     * into the notes, because dictating twice is not something an emergency leaves time for.
     */
    public void extractFromSpeech() {
        final String spoken = getTranscript();
        if (spoken.isEmpty() || Boolean.TRUE.equals(working.getValue())) {
            return;
        }
        working.setValue(true);
        services.capture.extract(CaptureRequest.speech(spoken), result -> {
            working.setValue(false);
            ready.setValue(new Event<>(result.isSuccess() && result.getData() != null
                    ? DraftPrefill.fromExtraction(result.getData(), ReferralDraft.CAPTURE_SPEECH, spoken)
                    : DraftPrefill.fromTranscriptOnly(spoken)));
        });
    }

    /** Reads the photo, then deletes it: the picture of the write-up is not kept on the phone. */
    public void extractFromPhoto(@NonNull File photo) {
        if (Boolean.TRUE.equals(working.getValue())) {
            return;
        }
        working.setValue(true);
        photoError.setValue(null);
        background.execute(() -> {
            String encoded;
            try {
                encoded = ImageEncoder.encode(photo);
            } catch (RuntimeException | OutOfMemoryError e) {
                encoded = null;
            }
            //noinspection ResultOfMethodCallIgnored
            photo.delete();
            final String image = encoded;
            main.post(() -> sendPhoto(image));
        });
    }

    private void sendPhoto(@Nullable String image) {
        if (cleared) {
            return;
        }
        if (image == null) {
            working.setValue(false);
            photoError.setValue(AppError.of(AppError.Kind.VALIDATION));
            return;
        }
        services.capture.extract(CaptureRequest.photo(image), result -> {
            working.setValue(false);
            if (result.isSuccess() && result.getData() != null) {
                ready.setValue(new Event<>(DraftPrefill.fromExtraction(result.getData(),
                        ReferralDraft.CAPTURE_PHOTO, null)));
            } else {
                photoError.setValue(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN));
            }
        });
    }

    @Override
    protected void onCleared() {
        cleared = true;
        background.shutdown();
    }
}
