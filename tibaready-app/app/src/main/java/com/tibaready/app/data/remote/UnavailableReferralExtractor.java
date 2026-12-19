package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.CaptureRequest;
import com.tibaready.app.data.model.ExtractedReferral;
import com.tibaready.app.data.repo.ReferralExtractor;

/**
 * The backend API has no endpoint that reads form fields out of speech or a photo, so this always
 * reports the service as unavailable. Callers fall back to keeping the spoken words as the
 * clinical notes, or to the empty form. Replace it when the backend gains such an endpoint.
 */
final class UnavailableReferralExtractor implements ReferralExtractor {

    @Override
    public void extract(@NonNull CaptureRequest request, @NonNull ResultCallback<ExtractedReferral> callback) {
        callback.onResult(Result.failure(AppError.of(AppError.Kind.UNAVAILABLE)));
    }
}
