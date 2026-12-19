package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.StructuredNote;
import com.tibaready.app.data.remote.ApiModels.DraftAiBody;
import com.tibaready.app.data.remote.ApiModels.DraftAiResponse;
import com.tibaready.app.data.repo.NoteStructurer;

import java.util.ArrayList;

/** Asks the backend's AI drafting endpoint to organise the notes. The backend holds the Claude API key. */
final class ApiNoteStructurer implements NoteStructurer {

    private final TibaApi api;

    ApiNoteStructurer(@NonNull TibaApi api) {
        this.api = api;
    }

    @Override
    public void structure(@NonNull String notes, @NonNull String language,
                          @NonNull ResultCallback<StructuredNote> callback) {
        String code = LANGUAGE_KISWAHILI.equals(language) ? LANGUAGE_KISWAHILI : LANGUAGE_ENGLISH;
        Calls.enqueue(api.draftAi(new DraftAiBody(notes, code)), result -> {
            if (!result.isSuccess()) {
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            StructuredNote note = toNote(result.getData());
            if (note == null) {
                callback.onResult(Result.failure(AppError.of(AppError.Kind.UNAVAILABLE)));
            } else {
                callback.onResult(Result.success(note));
            }
        });
    }

    private static StructuredNote toNote(DraftAiResponse response) {
        if (response == null || response.aiStructuredNotes == null) {
            return null;
        }
        StructuredNote note = new StructuredNote();
        note.situation = response.aiStructuredNotes.situation;
        note.background = response.aiStructuredNotes.background;
        note.observations = response.aiStructuredNotes.observations;
        note.missingFields = response.missingFields != null
                ? new ArrayList<>(response.missingFields) : new ArrayList<>();
        if (response.bilingualSummary != null) {
            note.summaryEn = response.bilingualSummary.en;
            note.summarySw = response.bilingualSummary.sw;
        }
        note.generatedBy = StructuredNote.SOURCE_AI;
        return note.isEmpty() ? null : note;
    }
}
