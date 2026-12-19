package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Typed view over a referral's {@code clinical_observations}, which the backend stores as
 * free-form JSON. The keys below are the ones this app writes. Reading is tolerant: another
 * client may have written different keys or types, and that must never break opening a referral.
 */
public final class Observations {

    public static final String AGE = "age_years";
    public static final String PREGNANCY_STATUS = "pregnancy_status";
    public static final String GESTATION_WEEKS = "gestation_weeks";
    public static final String GRAVIDA = "gravida";
    public static final String PARITY = "parity";
    public static final String URGENCY = "urgency";
    public static final String BP_SYSTOLIC = "bp_systolic";
    public static final String BP_DIASTOLIC = "bp_diastolic";
    public static final String PULSE = "pulse";
    public static final String RESP_RATE = "resp_rate";
    public static final String TEMPERATURE = "temperature_c";
    public static final String SPO2 = "spo2";

    @NonNull private final Map<String, Object> values;

    public Observations(@Nullable Map<String, Object> values) {
        this.values = values != null ? values : new LinkedHashMap<>();
    }

    /** Builds the map to store from a draft, leaving out anything not recorded. */
    @NonNull
    public static Map<String, Object> fromDraft(@NonNull ReferralDraft draft) {
        Map<String, Object> map = new LinkedHashMap<>();
        put(map, AGE, draft.patientAge);
        put(map, PREGNANCY_STATUS, draft.pregnancyStatus);
        put(map, GESTATION_WEEKS, draft.gestationWeeks);
        put(map, GRAVIDA, draft.gravida);
        put(map, PARITY, draft.parity);
        put(map, URGENCY, draft.urgency);
        put(map, BP_SYSTOLIC, draft.bpSystolic);
        put(map, BP_DIASTOLIC, draft.bpDiastolic);
        put(map, PULSE, draft.pulse);
        put(map, RESP_RATE, draft.respRate);
        put(map, TEMPERATURE, draft.temperature);
        put(map, SPO2, draft.spo2);
        return map;
    }

    private static void put(@NonNull Map<String, Object> map, @NonNull String key, @Nullable Object value) {
        if (value != null && !(value instanceof String && ((String) value).trim().isEmpty())) {
            map.put(key, value);
        }
    }

    @Nullable public Integer age() { return integer(AGE); }
    @Nullable public String pregnancyStatus() { return text(PREGNANCY_STATUS); }
    @Nullable public Integer gestationWeeks() { return integer(GESTATION_WEEKS); }
    @Nullable public Integer gravida() { return integer(GRAVIDA); }
    @Nullable public Integer parity() { return integer(PARITY); }
    @Nullable public Integer bpSystolic() { return integer(BP_SYSTOLIC); }
    @Nullable public Integer bpDiastolic() { return integer(BP_DIASTOLIC); }
    @Nullable public Integer pulse() { return integer(PULSE); }
    @Nullable public Integer respRate() { return integer(RESP_RATE); }
    @Nullable public Double temperature() { return number(TEMPERATURE); }
    @Nullable public Integer spo2() { return integer(SPO2); }

    /** The referring clinician's urgency judgement, or null if this referral carries none. */
    @Nullable
    public Urgency urgency() {
        String key = text(URGENCY);
        return key == null ? null : Urgency.fromKey(key);
    }

    @Nullable
    private String text(@NonNull String key) {
        Object value = values.get(key);
        if (value instanceof String && !((String) value).trim().isEmpty()) {
            return ((String) value).trim();
        }
        return null;
    }

    @Nullable
    private Double number(@NonNull String key) {
        Object value = values.get(key);
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof String) {
            try {
                return Double.valueOf(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @Nullable
    private Integer integer(@NonNull String key) {
        Double number = number(key);
        return number == null ? null : (int) Math.round(number);
    }
}
