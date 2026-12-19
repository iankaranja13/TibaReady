package com.tibaready.app.ui.common;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.R;
import com.tibaready.app.data.model.StructuredNote;
import com.tibaready.app.databinding.ViewStructuredNoteBinding;

import java.util.List;

/** Fills view_structured_note.xml, hiding any section the summary leaves empty. */
public final class StructuredNoteBinder {

    private StructuredNoteBinder() {
    }

    /**
     * @param showMissing whether to list what the notes leave out. Shown to the author (so they
     *                    can add it) and to the receiving doctor (so they know to ask).
     */
    public static void bind(@NonNull ViewStructuredNoteBinding binding, @Nullable StructuredNote note,
                            boolean showMissing) {
        if (note == null) {
            binding.getRoot().setVisibility(View.GONE);
            return;
        }
        binding.getRoot().setVisibility(View.VISIBLE);
        binding.noteSource.setText(note.isDemo() ? R.string.note_source_demo : R.string.note_source_ai);

        text(binding.groupSituation, binding.noteSituation, note.situation);
        text(binding.groupBackground, binding.noteBackground, note.background);
        text(binding.groupObservations, binding.noteObservations, note.observations);
        text(binding.groupSummaryEn, binding.noteSummaryEn, note.summaryEn);
        text(binding.groupSummarySw, binding.noteSummarySw, note.summarySw);
        if (showMissing) {
            list(binding.groupMissing, binding.noteMissing, note.missingFields);
        } else {
            binding.groupMissing.setVisibility(View.GONE);
        }
    }

    private static void text(@NonNull View group, @NonNull TextView view, @Nullable String value) {
        boolean empty = value == null || value.trim().isEmpty();
        group.setVisibility(empty ? View.GONE : View.VISIBLE);
        view.setText(empty ? null : value.trim());
    }

    private static void list(@NonNull View group, @NonNull TextView view, @Nullable List<String> items) {
        String bullets = Formatters.bullets(items);
        group.setVisibility(bullets.isEmpty() ? View.GONE : View.VISIBLE);
        view.setText(bullets);
    }
}
