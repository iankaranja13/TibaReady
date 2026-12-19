package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Lifecycle of a referral. The backend owns the state machine and validates every transition;
 * {@link com.tibaready.app.domain.ReferralPolicy} mirrors it only to decide which buttons to show.
 *
 * <p>Accepted is not transferred, transferred is not arrived, arrived is not completed: each is a
 * separate, explicit step taken by a named person.
 */
public enum ReferralStatus {
    /** Recorded, but not sent to any receiving facility yet. */
    SUBMITTED("submitted"),
    /** Sent to a receiving facility, which has not answered. */
    AWAITING_RESPONSE("awaiting_response"),
    /** The receiving facility has explicitly agreed to take the patient. */
    ACCEPTED("accepted"),
    DECLINED("declined"),
    /** The referring facility has handed the patient over for transfer. */
    TRANSFERRED("transferred"),
    IN_TRANSIT("in_transit"),
    /** The receiving facility has confirmed the patient arrived. */
    ARRIVED("arrived"),
    /** The receiving facility has closed the referral after taking over care. */
    COMPLETED("completed"),
    /** Passed to the county referral coordinator because no facility could be found. */
    ESCALATED("escalated"),
    /** A status this app version does not know about. */
    UNKNOWN("");

    public final String key;

    ReferralStatus(String key) {
        this.key = key;
    }

    @NonNull
    public static ReferralStatus fromKey(@Nullable String key) {
        for (ReferralStatus status : values()) {
            if (status != UNKNOWN && status.key.equals(key)) {
                return status;
            }
        }
        return UNKNOWN;
    }

    /** Still in progress: someone has something left to do. Only a completed referral is closed. */
    public boolean isOpen() {
        return this != COMPLETED;
    }

    /** No receiving facility has agreed yet, so the patient has nowhere to go. */
    public boolean isUnplaced() {
        return this == SUBMITTED || this == AWAITING_RESPONSE || this == DECLINED || this == ESCALATED;
    }

    /** A receiving facility has agreed and the patient is expected, on the way, or there. */
    public boolean isPlaced() {
        return this == ACCEPTED || this == TRANSFERRED || this == IN_TRANSIT || this == ARRIVED;
    }
}
