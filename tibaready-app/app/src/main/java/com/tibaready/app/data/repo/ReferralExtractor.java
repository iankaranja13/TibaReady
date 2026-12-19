package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.CaptureRequest;
import com.tibaready.app.data.model.ExtractedReferral;

/**
 * Reads referral details out of what a nurse dictated or photographed, so the form starts filled
 * in. This needs a server-side service that holds the Claude API key (the key never ships in the
 * app). The current backend API has no such endpoint, so outside demo mode this reports the
 * service as unavailable and the clinician fills the form in by hand.
 */
public interface ReferralExtractor {

    void extract(@NonNull CaptureRequest request, @NonNull ResultCallback<ExtractedReferral> callback);
}
