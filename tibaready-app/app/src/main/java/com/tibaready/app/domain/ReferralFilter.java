package com.tibaready.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * The tabs of the referral list and what belongs in each. Which tabs a user sees depends on what
 * their facility does: a facility can send referrals, receive them, or both.
 */
public enum ReferralFilter {
    /** Incoming requests nobody at this facility has answered yet. */
    NEEDS_RESPONSE,
    /** Incoming patients this facility has accepted and not yet closed. */
    EXPECTED,
    /** Shown only at a facility that both receives and sends: the referrals it sent that are still open. */
    SENT,
    /** Receiving facility: everything else. */
    HISTORY,
    /** Sending-only facility: referrals it sent that still need attention. */
    ACTIVE,
    /** Sending-only facility: everything else. */
    CLOSED;

    /**
     * A declined or escalated referral cannot be closed by the referring facility, so after this
     * long without any change it moves out of the active list.
     */
    private static final Duration UNPLACED_ATTENTION_WINDOW = Duration.ofHours(24);

    @NonNull
    public static List<ReferralFilter> forProfile(@Nullable Profile profile) {
        if (profile != null && profile.canReceive()) {
            return profile.canInitiate()
                    ? Arrays.asList(NEEDS_RESPONSE, EXPECTED, SENT, HISTORY)
                    : Arrays.asList(NEEDS_RESPONSE, EXPECTED, HISTORY);
        }
        return Arrays.asList(ACTIVE, CLOSED);
    }

    /** Returns the referrals that belong under this filter, in display order. */
    @NonNull
    public List<Referral> apply(@NonNull List<Referral> all, @Nullable String myFacilityId, @NonNull Instant now) {
        List<Referral> result = new ArrayList<>();
        for (Referral referral : all) {
            if (matches(referral, myFacilityId, now)) {
                result.add(referral);
            }
        }
        // The list carries no urgency, so unanswered requests are worked longest-waiting first.
        Collections.sort(result, this == NEEDS_RESPONSE ? LONGEST_WAITING_FIRST : NEWEST_FIRST);
        return result;
    }

    boolean matches(@NonNull Referral referral, @Nullable String myFacilityId, @NonNull Instant now) {
        boolean incoming = myFacilityId != null && myFacilityId.equals(referral.receivingFacilityId);
        boolean outgoing = myFacilityId != null && myFacilityId.equals(referral.referringFacilityId);
        ReferralStatus status = referral.referralStatus();
        switch (this) {
            case NEEDS_RESPONSE:
                return incoming && status == ReferralStatus.AWAITING_RESPONSE;
            case EXPECTED:
                return incoming && status.isPlaced();
            case SENT:
            case ACTIVE:
                return outgoing && needsAttention(referral, status, now);
            case HISTORY:
                return !NEEDS_RESPONSE.matches(referral, myFacilityId, now)
                        && !EXPECTED.matches(referral, myFacilityId, now)
                        && !SENT.matches(referral, myFacilityId, now);
            case CLOSED:
            default:
                return !ACTIVE.matches(referral, myFacilityId, now);
        }
    }

    private static boolean needsAttention(@NonNull Referral referral, @NonNull ReferralStatus status,
                                          @NonNull Instant now) {
        if (status == ReferralStatus.COMPLETED) {
            return false;
        }
        if (status == ReferralStatus.DECLINED || status == ReferralStatus.ESCALATED) {
            Instant changed = TimeUtil.parse(referral.updatedAt);
            return changed == null || Duration.between(changed, now).compareTo(UNPLACED_ATTENTION_WINDOW) < 0;
        }
        return true;
    }

    private static final Comparator<Referral> NEWEST_FIRST = (a, b) -> submitted(b).compareTo(submitted(a));
    private static final Comparator<Referral> LONGEST_WAITING_FIRST = (a, b) -> submitted(a).compareTo(submitted(b));

    @NonNull
    private static Instant submitted(@NonNull Referral referral) {
        Instant submitted = TimeUtil.parse(referral.submittedAt);
        return submitted != null ? submitted : Instant.EPOCH;
    }
}
