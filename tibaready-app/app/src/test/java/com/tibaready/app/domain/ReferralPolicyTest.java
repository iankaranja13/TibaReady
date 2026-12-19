package com.tibaready.app.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.domain.ReferralPolicy.Action;

import org.junit.Test;

import java.util.EnumSet;
import java.util.Set;

public class ReferralPolicyTest {

    private static Set<Action> actions(Profile profile, ReferralStatus status) {
        return ReferralPolicy.allowedActions(profile, Fixtures.referral("r", status));
    }

    @Test
    public void decisionRolesAnswerAnAwaitingReferralSentToTheirFacility() {
        for (String role : new String[]{"doctor", "on_call_obstetrician", "maternity_in_charge",
                "facility_referral_coordinator"}) {
            assertEquals(role, EnumSet.of(Action.ACCEPT, Action.DECLINE),
                    actions(Fixtures.profile(role, Fixtures.RECEIVER, false, true), ReferralStatus.AWAITING_RESPONSE));
        }
    }

    @Test
    public void nursesAndClinicalOfficersAtTheReceivingFacilityCannotAnswer() {
        assertTrue(actions(Fixtures.profile("nurse", Fixtures.RECEIVER, false, true),
                ReferralStatus.AWAITING_RESPONSE).isEmpty());
        assertTrue(actions(Fixtures.profile("clinical_officer", Fixtures.RECEIVER, false, true),
                ReferralStatus.AWAITING_RESPONSE).isEmpty());
    }

    @Test
    public void theReferringSideNeverAcceptsItsOwnReferral() {
        assertEquals(EnumSet.of(Action.ESCALATE),
                actions(Fixtures.profile("doctor", Fixtures.SENDER, true, false), ReferralStatus.AWAITING_RESPONSE));
    }

    @Test
    public void thePatientMovesOnlyAfterAcceptance() {
        Profile nurse = Fixtures.nurseAtSender();
        assertEquals(EnumSet.of(Action.ESCALATE), actions(nurse, ReferralStatus.SUBMITTED));
        assertEquals(EnumSet.of(Action.ESCALATE), actions(nurse, ReferralStatus.AWAITING_RESPONSE));
        assertEquals(EnumSet.of(Action.MARK_TRANSFERRED), actions(nurse, ReferralStatus.ACCEPTED));
        assertEquals(EnumSet.of(Action.MARK_IN_TRANSIT), actions(nurse, ReferralStatus.TRANSFERRED));
        assertTrue(actions(nurse, ReferralStatus.IN_TRANSIT).isEmpty());
        assertTrue(actions(nurse, ReferralStatus.ARRIVED).isEmpty());
        assertTrue(actions(nurse, ReferralStatus.COMPLETED).isEmpty());
    }

    @Test
    public void aDeclinedReferralCanBeSentElsewhereOrEscalated() {
        assertEquals(EnumSet.of(Action.REROUTE, Action.ESCALATE),
                actions(Fixtures.nurseAtSender(), ReferralStatus.DECLINED));
        assertEquals(EnumSet.of(Action.REROUTE), actions(Fixtures.nurseAtSender(), ReferralStatus.ESCALATED));
    }

    @Test
    public void theReceivingSideRecordsArrivalThenCompletes() {
        Profile doctor = Fixtures.doctorAtReceiver();
        assertTrue(actions(doctor, ReferralStatus.ACCEPTED).isEmpty());
        assertEquals(EnumSet.of(Action.MARK_ARRIVED), actions(doctor, ReferralStatus.TRANSFERRED));
        assertEquals(EnumSet.of(Action.MARK_ARRIVED), actions(doctor, ReferralStatus.IN_TRANSIT));
        assertEquals(EnumSet.of(Action.COMPLETE), actions(doctor, ReferralStatus.ARRIVED));
        assertTrue(actions(doctor, ReferralStatus.COMPLETED).isEmpty());
        assertTrue(actions(doctor, ReferralStatus.DECLINED).isEmpty());
    }

    @Test
    public void anyFacilityStaffMayRecordArrival() {
        assertEquals(EnumSet.of(Action.MARK_ARRIVED),
                actions(Fixtures.profile("nurse", Fixtures.RECEIVER, false, true), ReferralStatus.IN_TRANSIT));
    }

    @Test
    public void aFacilityOnNeitherEndCanDoNothing() {
        Profile outsider = Fixtures.profile("doctor", "fac-other", true, true);
        for (ReferralStatus status : ReferralStatus.values()) {
            assertTrue(status.name(), actions(outsider, status).isEmpty());
        }
    }

    @Test
    public void missingInputsAllowNothing() {
        Referral referral = Fixtures.referral("r", ReferralStatus.AWAITING_RESPONSE);
        assertTrue(ReferralPolicy.allowedActions(null, referral).isEmpty());
        assertTrue(ReferralPolicy.allowedActions(Fixtures.doctorAtReceiver(), null).isEmpty());
    }

    @Test
    public void anUnrecognisedStatusAllowsNothing() {
        Referral referral = Fixtures.referral("r", ReferralStatus.ACCEPTED);
        referral.status = "something_new";
        assertTrue(ReferralPolicy.allowedActions(Fixtures.nurseAtSender(), referral).isEmpty());
        assertTrue(ReferralPolicy.allowedActions(Fixtures.doctorAtReceiver(), referral).isEmpty());
    }
}
