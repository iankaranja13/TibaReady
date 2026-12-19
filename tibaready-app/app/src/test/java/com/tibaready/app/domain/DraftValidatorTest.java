package com.tibaready.app.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.domain.DraftValidator.Field;
import com.tibaready.app.domain.DraftValidator.Problem;

import org.junit.Test;

import java.util.Map;

public class DraftValidatorTest {

    @Test
    public void completePatientStepPasses() {
        assertTrue(DraftValidator.validatePatient(validDraft()).isEmpty());
    }

    @Test
    public void emptyPatientStepReportsEveryRequiredField() {
        Map<Field, Problem> problems = DraftValidator.validatePatient(new ReferralDraft());

        assertEquals(Problem.REQUIRED, problems.get(Field.PATIENT_REFERENCE));
        assertEquals(Problem.REQUIRED, problems.get(Field.PATIENT_AGE));
        assertEquals(Problem.REQUIRED, problems.get(Field.PREGNANCY_STATUS));
        assertEquals(Problem.REQUIRED, problems.get(Field.EMERGENCY_TYPE));
        assertEquals(Problem.REQUIRED, problems.get(Field.URGENCY));
        // Optional fields are not reported when blank.
        assertFalse(problems.containsKey(Field.GESTATION));
        assertFalse(problems.containsKey(Field.GRAVIDA));
        assertFalse(problems.containsKey(Field.PARITY));
    }

    @Test
    public void implausibleAgeAndGestationAreRejected() {
        ReferralDraft draft = validDraft();
        draft.patientAge = 7;
        draft.gestationWeeks = 60;

        Map<Field, Problem> problems = DraftValidator.validatePatient(draft);

        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.PATIENT_AGE));
        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.GESTATION));
    }

    @Test
    public void parityCannotExceedGravida() {
        ReferralDraft draft = validDraft();
        draft.gravida = 2;
        draft.parity = 3;

        assertEquals(Problem.INCONSISTENT, DraftValidator.validatePatient(draft).get(Field.PARITY));
    }

    @Test
    public void vitalSignsAreOptionalButNotesAreNot() {
        ReferralDraft draft = new ReferralDraft();
        draft.clinicalNotes = "short";

        Map<Field, Problem> problems = DraftValidator.validateClinical(draft);

        assertEquals(1, problems.size());
        assertEquals(Problem.REQUIRED, problems.get(Field.NOTES));
    }

    @Test
    public void bloodPressureNeedsBothNumbersInTheRightOrder() {
        ReferralDraft half = validDraft();
        half.bpDiastolic = null;
        assertEquals(Problem.INCONSISTENT, DraftValidator.validateClinical(half).get(Field.BLOOD_PRESSURE));

        ReferralDraft swapped = validDraft();
        swapped.bpSystolic = 60;
        swapped.bpDiastolic = 90;
        assertEquals(Problem.INCONSISTENT, DraftValidator.validateClinical(swapped).get(Field.BLOOD_PRESSURE));

        ReferralDraft mistyped = validDraft();
        mistyped.bpSystolic = 900;
        assertEquals(Problem.OUT_OF_RANGE, DraftValidator.validateClinical(mistyped).get(Field.BLOOD_PRESSURE));
    }

    @Test
    public void shockLevelVitalsAreAcceptedBecauseTheyAreWhyThePatientIsReferred() {
        ReferralDraft draft = validDraft();
        draft.bpSystolic = 60;
        draft.bpDiastolic = 30;
        draft.pulse = 160;
        draft.respRate = 40;
        draft.spo2 = 82;
        draft.temperature = 34.5;

        assertTrue(DraftValidator.validateClinical(draft).isEmpty());
    }

    @Test
    public void mistypedVitalsAreCaught() {
        ReferralDraft draft = validDraft();
        draft.pulse = 1200;
        draft.respRate = 0;
        draft.temperature = 368.0;
        draft.spo2 = 101;

        Map<Field, Problem> problems = DraftValidator.validateClinical(draft);

        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.PULSE));
        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.RESP_RATE));
        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.TEMPERATURE));
        assertEquals(Problem.OUT_OF_RANGE, problems.get(Field.SPO2));
    }

    @Test
    public void notesLongerThanTheLimitAreRejected() {
        ReferralDraft draft = validDraft();
        StringBuilder notes = new StringBuilder();
        while (notes.length() <= DraftValidator.NOTES_MAX_LENGTH) {
            notes.append("bleeding ");
        }
        draft.clinicalNotes = notes.toString();

        assertEquals(Problem.OUT_OF_RANGE, DraftValidator.validateClinical(draft).get(Field.NOTES));
    }

    @Test
    public void aReceivingFacilityMustBeChosen() {
        ReferralDraft draft = validDraft();
        assertEquals(Problem.REQUIRED, DraftValidator.validateFacility(draft).get(Field.FACILITY));

        draft.receivingFacilityId = "facility-1";
        assertTrue(DraftValidator.validateFacility(draft).isEmpty());
    }

    @Test
    public void patientReferenceMustFitTheBackendField() {
        ReferralDraft draft = validDraft();
        draft.patientReference = new String(new char[51]).replace('\0', 'X');
        assertEquals(Problem.OUT_OF_RANGE, DraftValidator.validatePatient(draft).get(Field.PATIENT_REFERENCE));

        draft.patientReference = new String(new char[50]).replace('\0', 'X');
        assertTrue(DraftValidator.validatePatient(draft).isEmpty());
    }

    @Test
    public void noFacilityIsAllowedOnlyWhenEscalatingToTheCounty() {
        ReferralDraft draft = validDraft();
        draft.escalateWithoutFacility = true;
        assertTrue(DraftValidator.validateFacility(draft).isEmpty());
    }

    private static ReferralDraft validDraft() {
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "KDHC-0042";
        draft.patientAge = 27;
        draft.pregnancyStatus = "postpartum";
        draft.emergencyType = "postpartum_haemorrhage";
        draft.urgency = "critical";
        draft.bpSystolic = 88;
        draft.bpDiastolic = 52;
        draft.clinicalNotes = "Delivered 40 minutes ago, heavy bleeding, uterus atonic.";
        return draft;
    }
}
