package com.tibaready.app.data.model;

import androidx.annotation.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A clinician's free-text notes reorganised into a handover structure by the backend's AI
 * drafting endpoint. It restates what the notes say and adds nothing. The referring clinician
 * reviews it before it is attached, and it is stored apart from the original notes
 * (in {@code ai_structured_notes}, with {@code clinician_confirmed}).
 */
public class StructuredNote implements Serializable {

    private static final long serialVersionUID = 2L;

    public static final String SOURCE_AI = "ai";
    public static final String SOURCE_DEMO = "demo";

    public String situation;
    public String background;
    public String observations;
    /** Details a receiving team would want that the notes do not contain. */
    public List<String> missingFields = new ArrayList<>();
    /** The same content in brief, in English and Kiswahili. */
    public String summaryEn;
    public String summarySw;
    public String generatedBy;

    public boolean isDemo() {
        return SOURCE_DEMO.equals(generatedBy);
    }

    public boolean isEmpty() {
        return blank(situation) && blank(background) && blank(observations)
                && blank(summaryEn) && blank(summarySw);
    }

    private static boolean blank(@Nullable String text) {
        return text == null || text.trim().isEmpty();
    }
}
