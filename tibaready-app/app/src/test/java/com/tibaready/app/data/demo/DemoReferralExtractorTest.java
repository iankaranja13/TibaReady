package com.tibaready.app.data.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.CaptureRequest;
import com.tibaready.app.data.model.ExtractedReferral;

import org.junit.Test;

public class DemoReferralExtractorTest {

    private static final String DICTATION = "27 years old gravida 3 para 3 delivered 40 minutes ago"
            + " PPH heavy bleeding BP 88 over 52 pulse 128 temperature 36.8 sats 94"
            + " resp rate 24 oxytocin given this is critical";

    @Test
    public void readsTheUsualPhrasingsOutOfDictation() {
        ExtractedReferral read = DemoReferralExtractor.extract(CaptureRequest.speech(DICTATION));

        assertEquals(Integer.valueOf(27), read.patientAge);
        assertEquals(Integer.valueOf(3), read.gravida);
        assertEquals(Integer.valueOf(3), read.parity);
        assertEquals("postpartum", read.pregnancyStatus);
        assertEquals("postpartum_haemorrhage", read.emergencyType);
        assertEquals("critical", read.urgency);
        assertEquals(Integer.valueOf(88), read.bpSystolic);
        assertEquals(Integer.valueOf(52), read.bpDiastolic);
        assertEquals(Integer.valueOf(128), read.pulse);
        assertEquals(Integer.valueOf(24), read.respRate);
        assertEquals(Double.valueOf(36.8), read.temperature);
        assertEquals(Integer.valueOf(94), read.spo2);
        assertEquals(DICTATION, read.clinicalNotes);
    }

    @Test
    public void leavesBlankWhatWasNotSaid() {
        ExtractedReferral read = DemoReferralExtractor.extract(
                CaptureRequest.speech("She is 34 weeks pregnant with a bad headache"));

        assertEquals(Integer.valueOf(34), read.gestationWeeks);
        assertEquals("antenatal", read.pregnancyStatus);
        assertNull(read.patientAge);
        assertNull(read.emergencyType);
        assertNull(read.urgency);
        assertNull(read.bpSystolic);
        assertNull(read.pulse);
    }

    @Test
    public void outputIsLabelledAsDemoForSpeechAndPhoto() {
        assertTrue(DemoReferralExtractor.extract(CaptureRequest.speech("anything")).isDemo());
        assertTrue(DemoReferralExtractor.extract(CaptureRequest.photo("AAAA")).isDemo());
    }

    /** The script read aloud in demos, as a speech recogniser typically writes it. Keep it passing. */
    @Test
    public void theDemoScriptFillsTheForm() {
        ExtractedReferral read = DemoReferralExtractor.extract(CaptureRequest.speech(
                "This patient is 27 years old she delivered 40 minutes ago and has a postpartum hemorrhage"
                        + " she is still bleeding heavily blood pressure 88/52 pulse 128 temperature 36.8"
                        + " oxygen saturation 94% respiratory rate 24 I have given oxytocin and started"
                        + " IV fluids this is critical she needs blood and theatre"));

        assertEquals(Integer.valueOf(27), read.patientAge);
        assertEquals("postpartum", read.pregnancyStatus);
        assertEquals("postpartum_haemorrhage", read.emergencyType);
        assertEquals("critical", read.urgency);
        assertEquals(Integer.valueOf(88), read.bpSystolic);
        assertEquals(Integer.valueOf(52), read.bpDiastolic);
        assertEquals(Integer.valueOf(128), read.pulse);
        assertEquals(Double.valueOf(36.8), read.temperature);
        assertEquals(Integer.valueOf(94), read.spo2);
        assertEquals(Integer.valueOf(24), read.respRate);
        assertNull(read.gestationWeeks);
    }

    /** The longer phone-call style demo script, in two spellings a recogniser might produce. */
    @Test
    public void thePhoneCallDemoScriptFillsTheForm() {
        String[] heard = {
                "I am nurse Mary calling from Mwangaza Health Centre I need to initiate an emergency maternal"
                        + " referral for a patient with suspected postpartum haemorrhage the patient is a"
                        + " 28-year-old woman reference number SYN-PPH-2026-001 she delivered approximately 30"
                        + " minutes ago and has developed heavy vaginal bleeding following delivery her current"
                        + " blood pressure is 85 over 55 her pulse rate is 125 beats per minute and her oxygen"
                        + " saturation is 94 percent the patient appears weak and dizzy we urgently need a"
                        + " receiving hospital with blood transfusion services this is an urgent referral",
                "I am nurse Mary calling from mwangaza health center the patient with suspected postpartum"
                        + " hemorrhage is a 28 year old woman reference number sin pph 2026 001 she delivered"
                        + " approximately 30 minutes ago her current blood pressure is 85/55 her pulse rate is"
                        + " 125 beats per minute and her oxygen saturation is 94% this is an urgent referral"};
        for (String words : heard) {
            ExtractedReferral read = DemoReferralExtractor.extract(CaptureRequest.speech(words));

            assertEquals(Integer.valueOf(28), read.patientAge);
            assertEquals("postpartum", read.pregnancyStatus);
            assertEquals("postpartum_haemorrhage", read.emergencyType);
            assertEquals("urgent", read.urgency);
            assertEquals(Integer.valueOf(85), read.bpSystolic);
            assertEquals(Integer.valueOf(55), read.bpDiastolic);
            assertEquals(Integer.valueOf(125), read.pulse);
            assertEquals(Integer.valueOf(94), read.spo2);
            assertNull(read.gestationWeeks);
            assertNull(read.respRate);
            assertNull(read.temperature);
        }
    }
}
