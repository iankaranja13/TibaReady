package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** How quickly the patient needs definitive care, as judged by the referring clinician. */
public enum Urgency {
    /** Life-threatening now. */
    CRITICAL("critical", 0),
    URGENT("urgent", 1),
    /** Needs higher-level care but is stable for transfer. */
    STABLE("stable", 2);

    public final String key;
    /** Sort order, most urgent first. */
    public final int rank;

    Urgency(String key, int rank) {
        this.key = key;
        this.rank = rank;
    }

    @NonNull
    public static Urgency fromKey(@Nullable String key) {
        for (Urgency urgency : values()) {
            if (urgency.key.equals(key)) {
                return urgency;
            }
        }
        // An unrecognised value is treated as urgent so it is never sorted below known urgent work.
        return URGENT;
    }
}
