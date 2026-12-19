package com.tibaready.app.data.model;

import androidx.annotation.Nullable;

public enum PregnancyStatus {
    ANTENATAL("antenatal"),
    IN_LABOUR("in_labour"),
    POSTPARTUM("postpartum");

    public final String key;

    PregnancyStatus(String key) {
        this.key = key;
    }

    @Nullable
    public static PregnancyStatus fromKey(@Nullable String key) {
        for (PregnancyStatus status : values()) {
            if (status.key.equals(key)) {
                return status;
            }
        }
        return null;
    }
}
