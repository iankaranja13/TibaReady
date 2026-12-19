package com.tibaready.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.ReferralDraft;

import java.util.EnumMap;
import java.util.Map;

/**
 * Checks a referral draft one step at a time. Ranges are plausibility bounds that catch typing
 * slips (a pulse of 1100, a diastolic above the systolic); they are not clinical thresholds.
 */
public final class DraftValidator {

    public enum Field {
        PATIENT_REFERENCE, PATIENT_AGE, PREGNANCY_STATUS, GESTATION, GRAVIDA, PARITY,
        EMERGENCY_TYPE, URGENCY,
        BLOOD_PRESSURE, PULSE, RESP_RATE, TEMPERATURE, SPO2, NOTES,
        FACILITY
    }

    public enum Problem {
        REQUIRED,
        OUT_OF_RANGE,
        /** Values that contradict each other, e.g. parity above gravida or only half a blood pressure. */
        INCONSISTENT
    }

    /** The backend's limit on a patient reference. */
    public static final int REFERENCE_MAX_LENGTH = 50;
    public static final int NOTES_MIN_LENGTH = 10;
    public static final int NOTES_MAX_LENGTH = 4000;

    private DraftValidator() {
    }

    @NonNull
    public static Map<Field, Problem> validatePatient(@NonNull ReferralDraft d) {
        Map<Field, Problem> problems = new EnumMap<>(Field.class);
        if (isBlank(d.patientReference)) {
            problems.put(Field.PATIENT_REFERENCE, Problem.REQUIRED);
        } else if (d.patientReference.trim().length() > REFERENCE_MAX_LENGTH) {
            problems.put(Field.PATIENT_REFERENCE, Problem.OUT_OF_RANGE);
        }
        if (d.patientAge == null) {
            problems.put(Field.PATIENT_AGE, Problem.REQUIRED);
        } else if (outside(d.patientAge, 10, 60)) {
            problems.put(Field.PATIENT_AGE, Problem.OUT_OF_RANGE);
        }
        if (PregnancyStatus.fromKey(d.pregnancyStatus) == null) {
            problems.put(Field.PREGNANCY_STATUS, Problem.REQUIRED);
        }
        if (d.gestationWeeks != null && outside(d.gestationWeeks, 4, 45)) {
            problems.put(Field.GESTATION, Problem.OUT_OF_RANGE);
        }
        if (d.gravida != null && outside(d.gravida, 1, 20)) {
            problems.put(Field.GRAVIDA, Problem.OUT_OF_RANGE);
        }
        if (d.parity != null && outside(d.parity, 0, 20)) {
            problems.put(Field.PARITY, Problem.OUT_OF_RANGE);
        } else if (d.parity != null && d.gravida != null && d.parity > d.gravida) {
            problems.put(Field.PARITY, Problem.INCONSISTENT);
        }
        if (isBlank(d.emergencyType)) {
            problems.put(Field.EMERGENCY_TYPE, Problem.REQUIRED);
        }
        if (isBlank(d.urgency)) {
            problems.put(Field.URGENCY, Problem.REQUIRED);
        }
        return problems;
    }

    @NonNull
    public static Map<Field, Problem> validateClinical(@NonNull ReferralDraft d) {
        Map<Field, Problem> problems = new EnumMap<>(Field.class);
        if ((d.bpSystolic == null) != (d.bpDiastolic == null)) {
            problems.put(Field.BLOOD_PRESSURE, Problem.INCONSISTENT);
        } else if (d.bpSystolic != null) {
            if (outside(d.bpSystolic, 40, 300) || outside(d.bpDiastolic, 20, 200)) {
                problems.put(Field.BLOOD_PRESSURE, Problem.OUT_OF_RANGE);
            } else if (d.bpDiastolic >= d.bpSystolic) {
                problems.put(Field.BLOOD_PRESSURE, Problem.INCONSISTENT);
            }
        }
        if (d.pulse != null && outside(d.pulse, 20, 250)) {
            problems.put(Field.PULSE, Problem.OUT_OF_RANGE);
        }
        if (d.respRate != null && outside(d.respRate, 4, 80)) {
            problems.put(Field.RESP_RATE, Problem.OUT_OF_RANGE);
        }
        if (d.temperature != null && (d.temperature < 30.0 || d.temperature > 45.0)) {
            problems.put(Field.TEMPERATURE, Problem.OUT_OF_RANGE);
        }
        if (d.spo2 != null && outside(d.spo2, 50, 100)) {
            problems.put(Field.SPO2, Problem.OUT_OF_RANGE);
        }
        String notes = d.clinicalNotes == null ? "" : d.clinicalNotes.trim();
        if (notes.length() < NOTES_MIN_LENGTH) {
            problems.put(Field.NOTES, Problem.REQUIRED);
        } else if (notes.length() > NOTES_MAX_LENGTH) {
            problems.put(Field.NOTES, Problem.OUT_OF_RANGE);
        }
        return problems;
    }

    @NonNull
    public static Map<Field, Problem> validateFacility(@NonNull ReferralDraft d) {
        Map<Field, Problem> problems = new EnumMap<>(Field.class);
        // Having no facility is allowed only as a deliberate choice to hand the search to the county.
        if (isBlank(d.receivingFacilityId) && !d.escalateWithoutFacility) {
            problems.put(Field.FACILITY, Problem.REQUIRED);
        }
        return problems;
    }

    private static boolean outside(int value, int min, int max) {
        return value < min || value > max;
    }

    private static boolean isBlank(@Nullable String s) {
        return s == null || s.trim().isEmpty();
    }
}
