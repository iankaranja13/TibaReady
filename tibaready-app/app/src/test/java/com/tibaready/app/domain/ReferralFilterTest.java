package com.tibaready.app.domain;

import static org.junit.Assert.assertEquals;

import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;

import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ReferralFilterTest {

    private static final Instant NOW = Instant.parse("2026-03-01T12:00:00Z");

    private static Referral referral(String id, ReferralStatus status, String submitted, String updated) {
        Referral referral = Fixtures.referral(id, status);
        referral.submittedAt = submitted;
        referral.updatedAt = updated;
        return referral;
    }

    private static List<String> ids(List<Referral> referrals) {
        List<String> ids = new ArrayList<>();
        for (Referral referral : referrals) {
            ids.add(referral.id);
        }
        return ids;
    }

    @Test
    public void tabsFollowWhatTheFacilityDoes() {
        assertEquals(Arrays.asList(ReferralFilter.ACTIVE, ReferralFilter.CLOSED),
                ReferralFilter.forProfile(Fixtures.nurseAtSender()));
        assertEquals(Arrays.asList(ReferralFilter.NEEDS_RESPONSE, ReferralFilter.EXPECTED, ReferralFilter.HISTORY),
                ReferralFilter.forProfile(Fixtures.doctorAtReceiver()));
        assertEquals(Arrays.asList(ReferralFilter.NEEDS_RESPONSE, ReferralFilter.EXPECTED,
                        ReferralFilter.SENT, ReferralFilter.HISTORY),
                ReferralFilter.forProfile(Fixtures.profile("doctor", Fixtures.RECEIVER, true, true)));
        assertEquals(Arrays.asList(ReferralFilter.ACTIVE, ReferralFilter.CLOSED), ReferralFilter.forProfile(null));
    }

    @Test
    public void unansweredRequestsAreWorkedLongestWaitingFirst() {
        List<Referral> all = Arrays.asList(
                referral("newer", ReferralStatus.AWAITING_RESPONSE, "2026-03-01T11:50:00Z", null),
                referral("older", ReferralStatus.AWAITING_RESPONSE, "2026-03-01T11:10:00Z", null),
                referral("accepted", ReferralStatus.ACCEPTED, "2026-03-01T10:00:00Z", null));

        assertEquals(Arrays.asList("older", "newer"),
                ids(ReferralFilter.NEEDS_RESPONSE.apply(all, Fixtures.RECEIVER, NOW)));
    }

    @Test
    public void aRequestSentToAnotherFacilityNeverNeedsMyResponse() {
        List<Referral> all = Arrays.asList(
                referral("mine-out", ReferralStatus.AWAITING_RESPONSE, "2026-03-01T11:00:00Z", null));

        assertEquals(0, ReferralFilter.NEEDS_RESPONSE.apply(all, Fixtures.SENDER, NOW).size());
        assertEquals(Arrays.asList("mine-out"), ids(ReferralFilter.ACTIVE.apply(all, Fixtures.SENDER, NOW)));
    }

    @Test
    public void expectedHoldsAcceptedPatientsUntilCompleted() {
        List<Referral> all = Arrays.asList(
                referral("accepted", ReferralStatus.ACCEPTED, "2026-03-01T09:00:00Z", null),
                referral("transit", ReferralStatus.IN_TRANSIT, "2026-03-01T10:00:00Z", null),
                referral("arrived", ReferralStatus.ARRIVED, "2026-03-01T08:00:00Z", null),
                referral("done", ReferralStatus.COMPLETED, "2026-03-01T07:00:00Z", null),
                referral("declined", ReferralStatus.DECLINED, "2026-03-01T06:00:00Z", "2026-03-01T06:10:00Z"));

        assertEquals(Arrays.asList("transit", "accepted", "arrived"),
                ids(ReferralFilter.EXPECTED.apply(all, Fixtures.RECEIVER, NOW)));
        assertEquals(Arrays.asList("done", "declined"),
                ids(ReferralFilter.HISTORY.apply(all, Fixtures.RECEIVER, NOW)));
    }

    @Test
    public void aDeclinedReferralStaysActiveForTheSenderForADay() {
        List<Referral> all = Arrays.asList(
                referral("fresh-decline", ReferralStatus.DECLINED, "2026-03-01T09:00:00Z", "2026-03-01T09:30:00Z"),
                referral("old-decline", ReferralStatus.DECLINED, "2026-02-27T09:00:00Z", "2026-02-27T09:30:00Z"),
                referral("old-escalation", ReferralStatus.ESCALATED, "2026-02-26T09:00:00Z", "2026-02-26T09:30:00Z"),
                referral("done", ReferralStatus.COMPLETED, "2026-03-01T07:00:00Z", "2026-03-01T08:00:00Z"));

        assertEquals(Arrays.asList("fresh-decline"), ids(ReferralFilter.ACTIVE.apply(all, Fixtures.SENDER, NOW)));
        assertEquals(Arrays.asList("done", "old-decline", "old-escalation"),
                ids(ReferralFilter.CLOSED.apply(all, Fixtures.SENDER, NOW)));
    }

    @Test
    public void everyReferralAppearsUnderExactlyOneTab() {
        List<Referral> all = new ArrayList<>();
        int n = 0;
        for (ReferralStatus status : ReferralStatus.values()) {
            all.add(referral("r" + n++, status, "2026-03-01T09:00:00Z", "2026-03-01T09:30:00Z"));
            Referral outgoing = referral("r" + n++, status, "2026-03-01T09:00:00Z", "2026-02-20T09:30:00Z");
            outgoing.referringFacilityId = Fixtures.RECEIVER;
            outgoing.receivingFacilityId = "fac-third";
            all.add(outgoing);
        }
        int shown = 0;
        for (ReferralFilter filter : ReferralFilter.forProfile(Fixtures.profile("doctor", Fixtures.RECEIVER, true, true))) {
            shown += filter.apply(all, Fixtures.RECEIVER, NOW).size();
        }
        assertEquals(all.size(), shown);

        shown = ReferralFilter.ACTIVE.apply(all, Fixtures.SENDER, NOW).size()
                + ReferralFilter.CLOSED.apply(all, Fixtures.SENDER, NOW).size();
        assertEquals(all.size(), shown);
    }
}
