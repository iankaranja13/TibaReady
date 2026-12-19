package com.tibaready.app.data.demo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.data.model.StructuredNote;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Offline stand-in for the backend's AI drafting endpoint, used only in demo mode so the review
 * flow can be explored without a server. It sorts sentences by keyword; it does not understand
 * the notes, and its output is labelled as sample output wherever it is shown. Like the real
 * service it only rearranges what was written and never adds clinical content.
 */
public final class DemoNoteStructurer {

    private static final int SUMMARY_LIMIT = 220;

    private DemoNoteStructurer() {
    }

    @NonNull
    public static StructuredNote structure(@Nullable String rawNotes) {
        StructuredNote note = new StructuredNote();
        note.generatedBy = StructuredNote.SOURCE_DEMO;

        String notes = rawNotes == null ? "" : rawNotes.trim();
        List<String> situation = new ArrayList<>();
        List<String> background = new ArrayList<>();
        List<String> observations = new ArrayList<>();
        for (String sentence : notes.split("(?<=[.!?])\\s+|\\n+")) {
            String s = sentence.trim();
            if (s.isEmpty()) {
                continue;
            }
            String lower = s.toLowerCase(Locale.ENGLISH);
            if (containsAny(lower, "bp ", "bp:", "blood pressure", "pulse", "temp", "spo2", "sats",
                    "resp", "fundus", "uterus", "pallor", "pale", "fhr", "fetal heart", "ml", "urine")) {
                observations.add(s);
            } else if (containsAny(lower, "anc", "previous", "history", "hx", "known", "para ", "gravida",
                    "g1", "g2", "g3", "g4", "g5", "weeks", "lmp")) {
                background.add(s);
            } else {
                situation.add(s);
            }
        }
        note.situation = join(situation);
        note.background = join(background);
        note.observations = join(observations);

        String lowerNotes = notes.toLowerCase(Locale.ENGLISH);
        addIfMissing(note.missingFields, lowerNotes, "Blood pressure", "bp", "blood pressure");
        addIfMissing(note.missingFields, lowerNotes, "Pulse", "pulse", "heart rate", " hr ");
        addIfMissing(note.missingFields, lowerNotes, "Gestation", "weeks", "/40", "gestation", "term");
        addIfMissing(note.missingFields, lowerNotes, "Interventions given", "given", "started",
                "administered", "commenced", "inserted");
        addIfMissing(note.missingFields, lowerNotes, "Time of onset", "ago", "since", "at ", "onset");

        String brief = notes.length() > SUMMARY_LIMIT ? notes.substring(0, SUMMARY_LIMIT).trim() + "…" : notes;
        note.summaryEn = brief;
        // No translation is attempted offline; the real service writes the Kiswahili summary.
        note.summarySw = null;
        return note;
    }

    private static void addIfMissing(@NonNull List<String> missing, @NonNull String lowerNotes,
                                     @NonNull String label, @NonNull String... hints) {
        if (!containsAny(lowerNotes, hints)) {
            missing.add(label);
        }
    }

    private static boolean containsAny(@NonNull String haystack, @NonNull String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String join(@NonNull List<String> sentences) {
        if (sentences.isEmpty()) {
            return null;
        }
        StringBuilder joined = new StringBuilder();
        for (String sentence : sentences) {
            if (joined.length() > 0) {
                joined.append(' ');
            }
            joined.append(sentence);
        }
        return joined.toString();
    }
}
