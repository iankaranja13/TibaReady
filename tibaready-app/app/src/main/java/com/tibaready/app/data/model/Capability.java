package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * A service a patient may need at the receiving facility. Keys are the backend's capability
 * codes, used in {@code required_resources} and when asking the server for matching facilities.
 *
 * <p>A capability with a {@link #resource} is only matched when the facility's live readiness
 * for that resource is fresh; the others only need to be verified by the county.
 */
public enum Capability {
    BLOOD_TRANSFUSION("blood_transfusion", ReadinessResource.BLOOD_TRANSFUSION),
    OPERATING_THEATRE("operating_theatre", ReadinessResource.OPERATING_THEATRE),
    ANAESTHESIA("anaesthesia", ReadinessResource.ANAESTHESIA),
    OBSTETRIC_SERVICES("obstetric_services", ReadinessResource.OBSTETRIC_STAFF),
    MATERNITY("maternity", ReadinessResource.MATERNITY_BEDS),
    CRITICAL_CARE("critical_care", ReadinessResource.CRITICAL_CARE),
    NEONATAL_CARE("neonatal_care", ReadinessResource.NEONATAL_SUPPORT),
    LABORATORY("laboratory", null),
    BEMONC("bemonc", null),
    CEMONC("cemonc", null);

    public final String key;
    /** The live readiness resource this capability depends on, or null if it has none. */
    @Nullable public final ReadinessResource resource;

    Capability(String key, @Nullable ReadinessResource resource) {
        this.key = key;
        this.resource = resource;
    }

    @Nullable
    public static Capability fromKey(@Nullable String key) {
        for (Capability capability : values()) {
            if (capability.key.equals(key)) {
                return capability;
            }
        }
        return null;
    }

    /** Converts stored keys to capabilities, keeping declaration order and dropping unknown keys. */
    @NonNull
    public static List<Capability> fromKeys(@Nullable Collection<String> keys) {
        List<Capability> result = new ArrayList<>();
        if (keys == null) {
            return result;
        }
        for (Capability capability : values()) {
            if (keys.contains(capability.key)) {
                result.add(capability);
            }
        }
        return result;
    }

    @NonNull
    public static ArrayList<String> toKeys(@NonNull Collection<Capability> capabilities) {
        ArrayList<String> keys = new ArrayList<>();
        for (Capability capability : values()) {
            if (capabilities.contains(capability)) {
                keys.add(capability.key);
            }
        }
        return keys;
    }
}
