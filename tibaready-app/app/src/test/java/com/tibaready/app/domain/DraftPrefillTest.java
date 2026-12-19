package com.tibaready.app.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.ExtractedReferral;
import com.tibaready.app.data.model.ReferralDraft;

import org.junit.Test;

public class DraftPrefillTest {

    @Test
    public void carriesOverWhatWasRead() {
        ExtractedReferral read = new ExtractedReferral();
        read.patientAge = 27;
        read.pregnancyStatus = "in_labour";
        read.gestationWeeks = 39;
        read.emergencyType = "obstructed_labour";
        read.urgency = "urgent";
        read.bpSystolic = 130;
        read.bpDiastolic = 85;
        read.temperature = 37.2;
        read.clinicalNotes = "  In labour 18 hours, no progress.  ";

        ReferralDraft draft = DraftPrefill.fromExtraction(read, ReferralDraft.CAPTURE_PHOTO, null);

        assertEquals(Integer.valueOf(27), draft.patientAge);
        assertEquals("in_labour", draft.pregnancyStatus);
        assertEquals(Integer.valueOf(39), draft.gestationWeeks);
        assertEquals("obstructed_labour", draft.emergencyType);
        assertEquals("urgent", draft.urgency);
        assertEquals(Integer.valueOf(130), draft.bpSystolic);
        assertEquals(Double.valueOf(37.2), draft.temperature);
        assertEquals("In labour 18 hours, no progress.", draft.clinicalNotes);
        assertEquals(ReferralDraft.CAPTURE_PHOTO, draft.captureSource);
        assertFalse(draft.captureUnread);
    }

    @Test
    public void neverFillsInWhoThePatientIs() {
        ReferralDraft draft = DraftPrefill.fromExtraction(new ExtractedReferral(),
                ReferralDraft.CAPTURE_SPEECH, "Amina Wanjiru, 27 years old");

        assertNull(draft.patientReference);
    }

    @Test
    public void choicesTheAppDoesNotKnowAreLeftForTheClinician() {
        ExtractedReferral read = new ExtractedReferral();
        read.pregnancyStatus = "pregnant";
        read.emergencyType = "bleeding";
        read.urgency = "very urgent";

        ReferralDraft draft = DraftPrefill.fromExtraction(read, ReferralDraft.CAPTURE_SPEECH, null);

        assertNull(draft.pregnancyStatus);
        // Not silently filed under "other": an unrecognised emergency must be chosen by a person.
        assertNull(draft.emergencyType);
        assertNull(draft.urgency);
    }

    @Test
    public void gestationIsDroppedOnceThePatientHasDelivered() {
        ExtractedReferral read = new ExtractedReferral();
        read.pregnancyStatus = "postpartum";
        read.gestationWeeks = 40;

        assertNull(DraftPrefill.fromExtraction(read, ReferralDraft.CAPTURE_SPEECH, null).gestationWeeks);
    }

    @Test
    public void spokenWordsBecomeTheNotesWhenNoneCameBack() {
        ReferralDraft draft = DraftPrefill.fromExtraction(new ExtractedReferral(),
                ReferralDraft.CAPTURE_SPEECH, "heavy bleeding after delivery");

        assertEquals("heavy bleeding after delivery", draft.clinicalNotes);
    }

    @Test
    public void aFailedReadStillKeepsWhatTheNurseSaid() {
        ReferralDraft draft = DraftPrefill.fromTranscriptOnly(" heavy bleeding after delivery ");

        assertEquals("heavy bleeding after delivery", draft.clinicalNotes);
        assertTrue(draft.captureUnread);
        assertEquals(ReferralDraft.CAPTURE_SPEECH, draft.captureSource);
        assertNull(draft.emergencyType);
    }

    @Test
    public void demoOutputIsMarkedSoItIsNeverMistakenForAi() {
        ExtractedReferral read = new ExtractedReferral();
        read.generatedBy = ExtractedReferral.SOURCE_DEMO;

        assertTrue(DraftPrefill.fromExtraction(read, ReferralDraft.CAPTURE_SPEECH, null).captureDemo);
    }
}
