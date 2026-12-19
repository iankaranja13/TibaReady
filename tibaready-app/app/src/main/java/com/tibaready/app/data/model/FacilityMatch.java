package com.tibaready.app.data.model;

import androidx.annotation.NonNull;

import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Map;

/**
 * A facility the server found eligible for a patient: active, approved to receive maternal
 * emergencies, every required capability verified, and fresh readiness for each of them.
 * Matching is done by the server with explicit rules; the app only displays the result.
 */
public class FacilityMatch {

    @SerializedName("facility")
    public String facilityId;
    public String name;
    public int level;
    public String subCounty;
    public String registrationCode;
    public List<String> verifiedCapabilities;
    /** Readiness for the resources behind the required capabilities, keyed by resource code. */
    public Map<String, ReadinessCell> readiness;

    /** Set by the app: this facility has already declined this referral. */
    public transient boolean declined;

    /** How many of the needed resources are only "limited" right now. */
    public int limitedCount() {
        int count = 0;
        if (readiness != null) {
            for (ReadinessCell cell : readiness.values()) {
                if (cell != null && cell.effective() == ReadinessStatus.LIMITED) {
                    count++;
                }
            }
        }
        return count;
    }

    @NonNull
    public ReadinessStatus statusOf(@NonNull ReadinessResource resource) {
        ReadinessCell cell = readiness != null ? readiness.get(resource.key) : null;
        return cell != null ? cell.effective() : ReadinessStatus.UNKNOWN;
    }
}
