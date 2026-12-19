package com.tibaready.app.data.model;

/**
 * Form fields read from speech or a photo by the extraction service. Every field is null when the
 * source did not state it; nothing here is checked yet, and nothing is sent until the clinician
 * has been through the form. Enum-like fields hold the same keys as the model enums.
 *
 * <p>There is deliberately no patient name or identifier here: who the patient is gets entered by
 * the clinician, never read out of a recording or a photo.
 */
public class ExtractedReferral {

    public static final String SOURCE_CLAUDE = "claude";
    public static final String SOURCE_DEMO = "demo";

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

    public String generatedBy;
    public String model;

    public boolean isDemo() {
        return SOURCE_DEMO.equals(generatedBy);
    }
}
