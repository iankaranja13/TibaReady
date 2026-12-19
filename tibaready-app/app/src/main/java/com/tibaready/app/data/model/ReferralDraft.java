package com.tibaready.app.data.model;

import androidx.annotation.NonNull;

import java.io.Serializable;
import java.util.ArrayList;

/**
 * A referral being composed in the new-referral flow. Serializable so the form survives the
 * process being killed while the clinician is on a phone call.
 */
public class ReferralDraft implements Serializable {

    private static final long serialVersionUID = 2L;

    public static final String CAPTURE_SPEECH = "speech";
    public static final String CAPTURE_PHOTO = "photo";

    /**
     * Set when the form was filled in from dictation or a photo rather than typed, so the form
     * can tell the clinician to check it. Never sent to the server.
     */
    public String captureSource;
    /** The fill-in came from demo rules or sample data, not from the AI service. */
    public boolean captureDemo;
    /** Reading failed; only the spoken words were kept, as the clinical notes. */
    public boolean captureUnread;

    /** The facility's own reference for the patient (for example a register or file number). Never a name. */
    public String patientReference;
    public Integer patientAge;
    public String pregnancyStatus;
    public Integer gestationWeeks;
    public Integer gravida;
    public Integer parity;

    public String emergencyType;
    public String urgency;

    public Integer bpSystolic;
    public Integer bpDiastolic;
    public Integer pulse;
    public Integer respRate;
    public Double temperature;
    public Integer spo2;
    public String clinicalNotes;
    /** Treatment already given before transfer. Optional. */
    public String interventions;
    /** Language the clinician wants the AI summary in: "en" or "sw". */
    public String noteLanguage = "en";
    /** The AI summary, once the clinician has reviewed and chosen to attach it. */
    public StructuredNote structuredNote;

    public ArrayList<String> requiredResources = new ArrayList<>();
    /** True once the clinician has edited the needs, so emergency-type defaults stop overwriting them. */
    public boolean resourcesEdited;

    public String receivingFacilityId;
    public String receivingFacilityName;
    /**
     * Every facility to ask, in the order chosen, when the backend can ask several at once: the
     * first to accept takes the patient and the rest are released. {@link #receivingFacilityId}
     * is always the first of these.
     */
    public ArrayList<String> receivingFacilityIds = new ArrayList<>();
    public ArrayList<String> receivingFacilityNames = new ArrayList<>();
    /**
     * No facility could be chosen (none eligible, or all declined): record the referral without
     * one and pass it straight to the county referral coordinator.
     */
    public boolean escalateWithoutFacility;
    /** Whether facilities reporting only limited readiness are offered. */
    public boolean allowLimited = true;

    /**
     * Re-routing: the existing declined or escalated referral being sent to another facility, and
     * the facilities that already said no. The clinical content is not edited when re-routing.
     */
    public String rerouteReferralId;
    public String rerouteReference;
    public ArrayList<String> declinedFacilityIds = new ArrayList<>();

    /** True when the flow only picks another facility for an existing referral. */
    public boolean isReroute() {
        return rerouteReferralId != null;
    }

    /** Starts the facility step for a declined or escalated referral, or one that never had a facility. */
    @NonNull
    public static ReferralDraft rerouteOf(@NonNull Referral referral) {
        ReferralDraft draft = new ReferralDraft();
        Observations obs = referral.observations();
        draft.patientReference = referral.patientReference;
        draft.patientAge = obs.age();
        draft.pregnancyStatus = obs.pregnancyStatus();
        draft.gestationWeeks = obs.gestationWeeks();
        draft.gravida = obs.gravida();
        draft.parity = obs.parity();
        draft.emergencyType = referral.emergencyCategory;
        Urgency urgency = obs.urgency();
        draft.urgency = urgency != null ? urgency.key : null;
        draft.bpSystolic = obs.bpSystolic();
        draft.bpDiastolic = obs.bpDiastolic();
        draft.pulse = obs.pulse();
        draft.respRate = obs.respRate();
        draft.temperature = obs.temperature();
        draft.spo2 = obs.spo2();
        draft.clinicalNotes = referral.originalNotes;
        draft.interventions = referral.interventionsDocumented;
        draft.structuredNote = referral.aiStructuredNotes;
        if (referral.requiredResources != null) {
            draft.requiredResources = new ArrayList<>(referral.requiredResources);
        }
        draft.resourcesEdited = true;
        draft.rerouteReferralId = referral.id;
        draft.rerouteReference = referral.reference;
        draft.declinedFacilityIds = referral.declinedFacilityIds();
        return draft;
    }
}
