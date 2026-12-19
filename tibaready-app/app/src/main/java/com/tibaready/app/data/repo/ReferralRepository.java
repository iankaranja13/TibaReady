package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralStatus;

import java.util.List;

/**
 * Referrals visible to the signed-in user's facility. Every state change goes through the backend,
 * which checks who is asking and the current state, and returns the updated referral.
 */
public interface ReferralRepository {

    /**
     * How many facilities one referral can be sent to at once. The Django backend holds a single
     * receiving facility per referral, so it answers 1; the demo backend can ask several, and the
     * first to accept takes the patient.
     */
    default int maxFacilitiesPerReferral() {
        return 1;
    }

    /** Recent referrals sent or received by the user's facility, newest first. Summary fields only. */
    void listReferrals(@NonNull ResultCallback<List<Referral>> callback);

    /** One referral with its clinical detail, timeline and decisions. */
    void getReferral(@NonNull String id, @NonNull ResultCallback<Referral> callback);

    void createReferral(@NonNull ReferralDraft draft, @NonNull ResultCallback<Referral> callback);

    void accept(@NonNull String id, @Nullable String note, @NonNull ResultCallback<Referral> callback);

    /**
     * @param reasonKey  a {@link com.tibaready.app.data.model.DeclineReason} key
     * @param reasonText the clinician's explanation; the backend requires it
     */
    void decline(@NonNull String id, @NonNull String reasonKey, @NonNull String reasonText,
                 @NonNull ResultCallback<Referral> callback);

    /** Moves the referral to transferred, in transit, arrived or completed. */
    void updateStatus(@NonNull String id, @NonNull ReferralStatus status, @Nullable String note,
                      @NonNull ResultCallback<Referral> callback);

    /** Passes the referral to the county referral coordinator. */
    void escalate(@NonNull String id, @NonNull EscalationReason reason, @Nullable String note,
                  @NonNull ResultCallback<Referral> callback);

    /** Sends a declined or escalated referral to another receiving facility. */
    void reroute(@NonNull String id, @NonNull String receivingFacilityId,
                 @NonNull ResultCallback<Referral> callback);
}
