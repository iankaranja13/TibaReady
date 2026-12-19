package com.tibaready.app.data.model;

import com.google.gson.annotations.SerializedName;

/** A receiving facility's recorded answer to a referral. A re-routed referral has one per facility asked. */
public class ReferralDecision {

    public static final String ACCEPTED = "accepted";
    public static final String DECLINED = "declined";

    public String id;
    @SerializedName("receiving_facility")
    public String receivingFacilityId;
    public String receivingFacilityName;
    public String decision;
    /** {@link DeclineReason} key; optional. */
    public String declineReason;
    /** The clinician's own words. Always present on a decline. */
    public String reasonNotes;
    public String createdAt;

    public boolean isDecline() {
        return DECLINED.equals(decision);
    }
}
