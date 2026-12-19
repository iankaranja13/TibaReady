package com.tibaready.app.data.model;

/** Why a referral is being passed to the county coordinator. Keys are the backend's codes. */
public enum EscalationReason {
    NO_ELIGIBLE_FACILITY("no_eligible_facility"),
    MULTIPLE_DECLINES("multiple_declines"),
    NO_RESPONSE("no_response"),
    RESOURCES_UNAVAILABLE("resources_unavailable"),
    READINESS_UNKNOWN("readiness_unknown"),
    OTHER("other");

    public final String key;

    EscalationReason(String key) {
        this.key = key;
    }
}
