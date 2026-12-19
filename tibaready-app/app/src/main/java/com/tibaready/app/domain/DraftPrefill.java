package com.tibaready.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.ExtractedReferral;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.Urgency;

/**
 * Starts a referral draft from what was read out of speech or a photo. The result is a starting
 * point for the clinician to check in the form, never something to send as it stands: values are
 * carried over as read (the form's own validation flags implausible ones), and anything that is
 * not one of the app's known choices is left blank for the clinician to pick. Who the patient is
 * is never prefilled.
 */
public final class DraftPrefill {

    private DraftPrefill() {
    }

    /**
     * @param spoken for speech, the words as recognised; kept as the clinical notes when the
     *               extraction returned none, so nothing the nurse said is lost
     */
    @NonNull
    public static ReferralDraft fromExtraction(@NonNull ExtractedReferral read, @NonNull String source,
                                               @Nullable String spoken) {
        ReferralDraft draft = new ReferralDraft();
        draft.captureSource = source;
        draft.captureDemo = read.isDemo();

        draft.patientAge = read.patientAge;
        PregnancyStatus status = PregnancyStatus.fromKey(read.pregnancyStatus);
        draft.pregnancyStatus = status != null ? status.key : null;
        // Weeks of gestation do not apply once the patient has delivered.
        draft.gestationWeeks = status == PregnancyStatus.POSTPARTUM ? null : read.gestationWeeks;
        draft.gravida = read.gravida;
        draft.parity = read.parity;

        draft.emergencyType = knownEmergency(read.emergencyType);
        draft.urgency = knownUrgency(read.urgency);

        draft.bpSystolic = read.bpSystolic;
        draft.bpDiastolic = read.bpDiastolic;
        draft.pulse = read.pulse;
        draft.respRate = read.respRate;
        draft.temperature = read.temperature;
        draft.spo2 = read.spo2;

        String notes = trimToNull(read.clinicalNotes);
        draft.clinicalNotes = notes != null ? notes : trimToNull(spoken);
        return draft;
    }

    /** The extraction failed: keep the nurse's words as notes and leave the rest to fill in by hand. */
    @NonNull
    public static ReferralDraft fromTranscriptOnly(@NonNull String spoken) {
        ReferralDraft draft = new ReferralDraft();
        draft.captureSource = ReferralDraft.CAPTURE_SPEECH;
        draft.captureUnread = true;
        draft.clinicalNotes = trimToNull(spoken);
        return draft;
    }

    @Nullable
    private static String knownEmergency(@Nullable String key) {
        for (EmergencyType type : EmergencyType.values()) {
            if (type.key.equals(key)) {
                return type.key;
            }
        }
        return null;
    }

    @Nullable
    private static String knownUrgency(@Nullable String key) {
        for (Urgency urgency : Urgency.values()) {
            if (urgency.key.equals(key)) {
                return urgency.key;
            }
        }
        return null;
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
