package com.tibaready.app.data.model;

/** Which end of one referral the signed-in user's facility is on. A facility can be on either end of different referrals. */
public enum ReferralSide {
    /** The facility that sent the patient. */
    REFERRING,
    /** The facility asked to take the patient. */
    RECEIVING
}
