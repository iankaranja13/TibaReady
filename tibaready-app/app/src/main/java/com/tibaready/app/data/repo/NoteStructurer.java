package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.StructuredNote;

/**
 * Turns free-text clinical notes into a structured handover draft for the clinician to review.
 * The production implementation calls the backend, which holds the Claude API key; the key never
 * ships in the app. Only the notes and a language code are sent: no patient reference, no facility.
 */
public interface NoteStructurer {

    String LANGUAGE_ENGLISH = "en";
    String LANGUAGE_KISWAHILI = "sw";

    void structure(@NonNull String notes, @NonNull String language,
                   @NonNull ResultCallback<StructuredNote> callback);
}
