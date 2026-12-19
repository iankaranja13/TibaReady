package com.tibaready.app.data.repo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.Referral;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ReferralTrackerTest {

    private static Referral referral(String id, String status, String receiving) {
        Referral referral = new Referral();
        referral.id = id;
        referral.status = status;
        referral.receivingFacilityId = receiving;
        return referral;
    }

    @Test
    public void theFirstReadIsABaselineNotNews() {
        ReferralTracker tracker = new ReferralTracker();

        assertTrue(tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1"))).isEmpty());
    }

    @Test
    public void anEmptyFirstReadStillSetsTheBaseline() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Collections.emptyList());

        List<ReferralChange> changes = tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1")));

        assertEquals(1, changes.size());
        assertEquals(ReferralChange.Type.CREATED, changes.get(0).type);
    }

    @Test
    public void reportsNewReferralsAndStatusChangesFromElsewhere() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1")));

        List<ReferralChange> changes = tracker.observe(Arrays.asList(
                referral("a", "accepted", "f1"), referral("b", "awaiting_response", "f1")));

        assertEquals(2, changes.size());
        assertEquals(ReferralChange.Type.UPDATED, changes.get(0).type);
        assertEquals("a", changes.get(0).referral.id);
        assertEquals(ReferralChange.Type.CREATED, changes.get(1).type);
        assertFalse(changes.get(0).local);
    }

    @Test
    public void anUnchangedListIsNotNews() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Arrays.asList(referral("a", "accepted", "f1")));

        assertTrue(tracker.observe(Arrays.asList(referral("a", "accepted", "f1"))).isEmpty());
    }

    @Test
    public void aRerouteToAnotherFacilityIsAChange() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1")));

        assertEquals(1, tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f2"))).size());
    }

    @Test
    public void changesMadeOnThisDeviceAreNotReportedBack() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1")));
        tracker.recordLocal(referral("a", "accepted", "f1"));

        assertTrue(tracker.observe(Arrays.asList(referral("a", "accepted", "f1"))).isEmpty());
    }

    @Test
    public void signingOutForgetsTheBaseline() {
        ReferralTracker tracker = new ReferralTracker();
        tracker.observe(Arrays.asList(referral("a", "awaiting_response", "f1")));
        tracker.reset();

        assertTrue(tracker.observe(Arrays.asList(referral("b", "awaiting_response", "f1"))).isEmpty());
    }
}
