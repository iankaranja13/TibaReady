package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Maternal emergency categories. Keys are the backend's {@code emergency_category} codes.
 *
 * <p>{@link #typicalNeeds} pre-selects what such a patient commonly needs so the clinician
 * starts from a sensible list instead of a blank one. It is a convenience default, always shown
 * as editable, and must be reviewed by the clinical lead before deployment.
 */
public enum EmergencyType {
    PPH("postpartum_haemorrhage", Capability.BLOOD_TRANSFUSION, Capability.OPERATING_THEATRE,
            Capability.OBSTETRIC_SERVICES),
    APH("antepartum_haemorrhage", Capability.BLOOD_TRANSFUSION, Capability.OPERATING_THEATRE,
            Capability.ANAESTHESIA, Capability.OBSTETRIC_SERVICES),
    ECLAMPSIA("pre_eclampsia_eclampsia", Capability.OBSTETRIC_SERVICES, Capability.CRITICAL_CARE),
    OBSTRUCTED_LABOUR("obstructed_labour", Capability.OPERATING_THEATRE, Capability.ANAESTHESIA,
            Capability.OBSTETRIC_SERVICES),
    SEPSIS("maternal_sepsis", Capability.OBSTETRIC_SERVICES, Capability.CRITICAL_CARE),
    NEONATAL("neonatal_emergency", Capability.NEONATAL_CARE),
    OTHER("other");

    public final String key;
    @NonNull public final List<Capability> typicalNeeds;

    EmergencyType(String key, Capability... typicalNeeds) {
        this.key = key;
        this.typicalNeeds = Collections.unmodifiableList(Arrays.asList(typicalNeeds));
    }

    @NonNull
    public static EmergencyType fromKey(@Nullable String key) {
        for (EmergencyType type : values()) {
            if (type.key.equals(key)) {
                return type;
            }
        }
        return OTHER;
    }
}
