package com.tibaready.app.data.model;

import androidx.annotation.NonNull;

/**
 * What the nurse said, or a photo of a written referral note, to be turned into form fields.
 * Exactly one of {@link #transcript} and {@link #imageBase64} is set.
 *
 * <p>Unlike {@link NoteRequest}, this is raw material: it holds whatever was spoken or written,
 * which the app cannot screen for a patient's name. The screens ask the nurse to leave the name
 * out, and the extraction service must not return or keep one.
 */
public class CaptureRequest {

    public static final String MEDIA_JPEG = "image/jpeg";

    public String transcript;
    public String imageBase64;
    public String imageMediaType;

    @NonNull
    public static CaptureRequest speech(@NonNull String transcript) {
        CaptureRequest request = new CaptureRequest();
        request.transcript = transcript;
        return request;
    }

    @NonNull
    public static CaptureRequest photo(@NonNull String jpegBase64) {
        CaptureRequest request = new CaptureRequest();
        request.imageBase64 = jpegBase64;
        request.imageMediaType = MEDIA_JPEG;
        return request;
    }

    public boolean isPhoto() {
        return imageBase64 != null;
    }
}
