package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * An emergency referral request from one facility to another.
 *
 * <p>The list endpoint fills only the summary block. Clinical fields, the timeline and the
 * decisions come with the detail endpoint, and only for staff allowed to see clinical data.
 * The patient is identified by a pseudonymous reference; the backend stores no patient names.
 * Timestamps are ISO-8601 strings, parsed with {@link com.tibaready.app.core.TimeUtil#parse}.
 */
public class Referral {

    // Summary: present in list and detail.
    public String id;
    public String reference;
    public String patientReference;
    public String emergencyCategory;
    @SerializedName("referring_facility")
    public String referringFacilityId;
    public String referringFacilityName;
    /** Null while no receiving facility has been chosen. */
    @SerializedName("receiving_facility")
    public String receivingFacilityId;
    public String receivingFacilityName;
    public String status;
    public String submittedAt;
    public String updatedAt;
    public boolean isEscalated;

    // Detail only.
    public List<String> requiredResources;
    public String presentingComplaint;
    public String relevantHistory;
    public String originalNotes;
    /** Free-form on the server; this app writes the keys in {@link Observations}. */
    public Map<String, Object> clinicalObservations;
    public String interventionsDocumented;
    public StructuredNote aiStructuredNotes;
    public boolean clinicianConfirmed;
    public List<ReferralEvent> events;
    public List<ReferralDecision> decisions;

    /**
     * Every facility this referral was sent to, when more than one was asked at once. The first
     * to accept becomes {@link #receivingFacilityId}; until then that field holds the first asked.
     */
    public List<String> askedFacilityIds;
    public List<String> askedFacilityNames;
    /** Asked facilities that have said no while others are still deciding. */
    public List<String> declinedByFacilityIds;
    /** Facilities told they are no longer needed because another accepted first. */
    public List<String> releasedFacilityNames;
    /** As seen by a facility that was asked: another facility accepted first, so this one is released. */
    public boolean acceptedElsewhere;

    /** Still waiting, with more than one facility asked. */
    public boolean isAwaitingSeveral() {
        return referralStatus() == ReferralStatus.AWAITING_RESPONSE && askedFacilityNames != null
                && askedFacilityNames.size() > 1;
    }

    @NonNull
    public ReferralStatus referralStatus() {
        return ReferralStatus.fromKey(status);
    }

    @NonNull
    public EmergencyType emergency() {
        return EmergencyType.fromKey(emergencyCategory);
    }

    /** True when the detail fields were loaded (the list endpoint omits them). */
    public boolean hasDetail() {
        return events != null;
    }

    @NonNull
    public Observations observations() {
        return new Observations(clinicalObservations);
    }

    /** The most recent decision, or null if no facility has answered. Decisions arrive oldest first or newest first; this compares timestamps. */
    @Nullable
    public ReferralDecision latestDecision() {
        ReferralDecision latest = null;
        if (decisions != null) {
            for (ReferralDecision decision : decisions) {
                if (latest == null || (decision.createdAt != null && latest.createdAt != null
                        && decision.createdAt.compareTo(latest.createdAt) > 0)) {
                    latest = decision;
                }
            }
        }
        return latest;
    }

    /** Facilities that have already said no to this patient. */
    @NonNull
    public ArrayList<String> declinedFacilityIds() {
        ArrayList<String> ids = new ArrayList<>();
        if (decisions != null) {
            for (ReferralDecision decision : decisions) {
                if (decision.isDecline() && decision.receivingFacilityId != null
                        && !ids.contains(decision.receivingFacilityId)) {
                    ids.add(decision.receivingFacilityId);
                }
            }
        }
        return ids;
    }
}
