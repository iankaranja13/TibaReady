package com.tibaready.app.data.model;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** The signed-in staff member, from {@code GET auth/me/}, with their own facility attached. */
public class Profile implements Serializable {

    private static final long serialVersionUID = 2L;

    /** Roles the backend lets accept or decline a referral at the receiving facility. */
    private static final Set<String> DECISION_ROLES = new HashSet<>(Arrays.asList(
            "doctor", "on_call_obstetrician", "maternity_in_charge", "facility_referral_coordinator"));

    /** Server-computed flags. They shape the screens; the API enforces the rules regardless. */
    public static class Permissions implements Serializable {
        private static final long serialVersionUID = 1L;
        public boolean isCountyUser;
        public boolean canUpdateReadiness;
        public boolean canViewClinicalData;
    }

    public String id;
    public String email;
    public String fullName;
    public String designation;
    public String phone;
    /** Backend role code, e.g. {@code nurse} or {@code on_call_obstetrician}. */
    public String role;
    public String countyName;
    @SerializedName("facility")
    public String facilityId;
    public String facilityName;
    public Permissions permissions;

    /** The user's own facility, loaded after sign-in. Not part of the {@code auth/me/} response. */
    public Facility homeFacility;

    /** May answer incoming referrals. Nurses and clinical officers can read them but not decide. */
    public boolean canDecide() {
        return role != null && DECISION_ROLES.contains(role);
    }

    public boolean canInitiate() {
        return homeFacility != null && homeFacility.isActive() && homeFacility.canInitiateReferrals;
    }

    public boolean canReceive() {
        return homeFacility != null && homeFacility.receivesMaternalEmergencies();
    }

    public boolean canUpdateReadiness() {
        return permissions != null && permissions.canUpdateReadiness
                && homeFacility != null && homeFacility.isActive();
    }

    /** Which end of the referral this user's facility is on, or null if it is on neither. */
    @Nullable
    public ReferralSide sideOf(@Nullable Referral referral) {
        if (referral == null || facilityId == null) {
            return null;
        }
        if (facilityId.equals(referral.receivingFacilityId)) {
            return ReferralSide.RECEIVING;
        }
        if (facilityId.equals(referral.referringFacilityId)) {
            return ReferralSide.REFERRING;
        }
        return null;
    }
}
