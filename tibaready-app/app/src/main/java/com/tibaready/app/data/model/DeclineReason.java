package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Why a receiving facility could not take a patient. Tells the referring team what to look for
 * next. Keys are the backend's {@code decline_reason} categories.
 */
public enum DeclineReason {
    BLOOD_UNAVAILABLE("blood_unavailable"),
    THEATRE_UNAVAILABLE("theatre_unavailable"),
    SPECIALIST_UNAVAILABLE("specialist_unavailable"),
    MATERNITY_CAPACITY("maternity_capacity"),
    SERVICE_UNAVAILABLE("service_unavailable"),
    OTHER("other");

    public final String key;

    DeclineReason(String key) {
        this.key = key;
    }

    @NonNull
    public static DeclineReason fromKey(@Nullable String key) {
        for (DeclineReason reason : values()) {
            if (reason.key.equals(key)) {
                return reason;
            }
        }
        return OTHER;
    }
}
