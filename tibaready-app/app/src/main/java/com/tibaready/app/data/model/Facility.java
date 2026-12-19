package com.tibaready.app.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A health facility. The list endpoint fills only the identifying fields; contacts, capabilities
 * and readiness come with the detail endpoint.
 */
public class Facility implements Serializable {

    private static final long serialVersionUID = 2L;

    public static final String STATUS_ACTIVE = "active";

    public String id;
    public String name;
    public String registrationCode;
    /** Kenya Essential Package for Health level, 2 (dispensary) to 6 (national referral). */
    public int level;
    public String facilityType;
    public String countyName;
    public String subCounty;
    public String ward;
    public String phone;
    public String adminStatus;
    public boolean canInitiateReferrals;
    public boolean canReceiveReferrals;
    public boolean canReceiveMaternalEmergencies;

    public List<FacilityContact> contacts;
    public List<FacilityCapability> capabilities;
    /** Keyed by {@link ReadinessResource#key}. Null when only the list fields were loaded. */
    public Map<String, ReadinessCell> readiness;

    public boolean isActive() {
        return STATUS_ACTIVE.equals(adminStatus);
    }

    /** Whether new maternal emergency referrals may be sent here at all (before capability and readiness). */
    public boolean receivesMaternalEmergencies() {
        return isActive() && canReceiveReferrals && canReceiveMaternalEmergencies;
    }

    @Nullable
    public ReadinessCell cell(@NonNull ReadinessResource resource) {
        return readiness != null ? readiness.get(resource.key) : null;
    }

    @NonNull
    public ReadinessStatus readinessOf(@NonNull ReadinessResource resource) {
        ReadinessCell cell = cell(resource);
        return cell != null ? cell.effective() : ReadinessStatus.UNKNOWN;
    }

    /** Capability codes the county has verified for this facility. */
    @NonNull
    public List<String> verifiedCapabilityKeys() {
        List<String> keys = new ArrayList<>();
        if (capabilities != null) {
            for (FacilityCapability capability : capabilities) {
                if (capability.isVerified() && capability.capability != null) {
                    keys.add(capability.capability);
                }
            }
        }
        return keys;
    }

    /** The facility's own line, or failing that the first active contact with a number. */
    @Nullable
    public String callNumber() {
        if (phone != null && !phone.trim().isEmpty()) {
            return phone.trim();
        }
        if (contacts != null) {
            for (FacilityContact contact : contacts) {
                if (contact.isActive && contact.phone != null && !contact.phone.trim().isEmpty()) {
                    return contact.phone.trim();
                }
            }
        }
        return null;
    }
}
