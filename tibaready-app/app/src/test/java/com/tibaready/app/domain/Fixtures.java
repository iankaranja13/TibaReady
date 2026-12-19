package com.tibaready.app.domain;

import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;

/** Small builders shared by the domain tests. */
final class Fixtures {

    static final String SENDER = "fac-sender";
    static final String RECEIVER = "fac-receiver";

    private Fixtures() {
    }

    static Profile profile(String role, String facilityId, boolean initiates, boolean receives) {
        Facility home = new Facility();
        home.id = facilityId;
        home.adminStatus = "active";
        home.canInitiateReferrals = initiates;
        home.canReceiveReferrals = receives;
        home.canReceiveMaternalEmergencies = receives;
        Profile profile = new Profile();
        profile.role = role;
        profile.facilityId = facilityId;
        profile.homeFacility = home;
        return profile;
    }

    static Profile nurseAtSender() {
        return profile("nurse", SENDER, true, false);
    }

    static Profile doctorAtReceiver() {
        return profile("doctor", RECEIVER, false, true);
    }

    static Referral referral(String id, ReferralStatus status) {
        Referral referral = new Referral();
        referral.id = id;
        referral.status = status.key;
        referral.referringFacilityId = SENDER;
        referral.receivingFacilityId = RECEIVER;
        return referral;
    }
}
