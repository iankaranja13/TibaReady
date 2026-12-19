package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * What a facility's staff last reported for one resource. The server turns a report older than
 * the county's freshness window into {@link #UNKNOWN}; stale is never treated as available.
 */
public enum ReadinessStatus {
    AVAILABLE("available"),
    LIMITED("limited"),
    UNAVAILABLE("unavailable"),
    UNKNOWN("unknown");

    public final String key;

    ReadinessStatus(String key) {
        this.key = key;
    }

    @NonNull
    public static ReadinessStatus fromKey(@Nullable String key) {
        for (ReadinessStatus status : values()) {
            if (status.key.equalsIgnoreCase(String.valueOf(key))) {
                return status;
            }
        }
        return UNKNOWN;
    }
}
