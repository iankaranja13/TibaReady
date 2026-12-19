package com.tibaready.app.data.model;

import androidx.annotation.NonNull;

import java.io.Serializable;

/** One resource's readiness at one facility, as returned by the backend. */
public class ReadinessCell implements Serializable {

    private static final long serialVersionUID = 1L;

    /** What staff entered. */
    public String status;
    /** What may be relied on: the entered status, or "unknown" once it is too old. Absent in match results. */
    public String effectiveStatus;
    /** True when a status was entered but is now too old to rely on. */
    public boolean isStale;
    public String lastUpdated;
    /** Name of the staff member who entered it. */
    public String updatedBy;

    /** The status to act on. Match results carry only the already-effective status. */
    @NonNull
    public ReadinessStatus effective() {
        return ReadinessStatus.fromKey(effectiveStatus != null ? effectiveStatus : status);
    }

    @NonNull
    public ReadinessStatus entered() {
        return ReadinessStatus.fromKey(status);
    }
}
