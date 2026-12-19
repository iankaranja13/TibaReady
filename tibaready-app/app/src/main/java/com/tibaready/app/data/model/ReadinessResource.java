package com.tibaready.app.data.model;

import androidx.annotation.Nullable;

/** The live resources a facility reports readiness for. Keys match the backend's resource codes. */
public enum ReadinessResource {
    BLOOD_TRANSFUSION("blood_transfusion"),
    OPERATING_THEATRE("operating_theatre"),
    ANAESTHESIA("anaesthesia"),
    OBSTETRIC_STAFF("obstetric_staff"),
    MATERNITY_BEDS("maternity_beds"),
    CRITICAL_CARE("critical_care"),
    NEONATAL_SUPPORT("neonatal_support");

    public final String key;

    ReadinessResource(String key) {
        this.key = key;
    }

    @Nullable
    public static ReadinessResource fromKey(@Nullable String key) {
        for (ReadinessResource resource : values()) {
            if (resource.key.equals(key)) {
                return resource;
            }
        }
        return null;
    }
}
