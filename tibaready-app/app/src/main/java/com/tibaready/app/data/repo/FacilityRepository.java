package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;

import java.util.List;
import java.util.Map;

/** Facility directory, live readiness and server-side matching. */
public interface FacilityRepository {

    /**
     * Facilities in the user's county that can receive referrals, each with its capabilities and
     * current readiness. The user's own facility is left out.
     */
    void listReceivingFacilities(@NonNull ResultCallback<List<Facility>> callback);

    void getFacility(@NonNull String id, @NonNull ResultCallback<Facility> callback);

    /**
     * Asks the server which facilities are eligible for a patient needing these capabilities.
     * The rules are the server's: active, approved for maternal emergencies, each capability
     * verified, and readiness reported recently as available (or limited, if allowed).
     *
     * @param capabilityKeys at least one {@link com.tibaready.app.data.model.Capability} key
     */
    void matchFacilities(@NonNull List<String> capabilityKeys, @Nullable String emergencyCategory,
                         boolean allowLimited, @NonNull ResultCallback<List<FacilityMatch>> callback);

    /**
     * Reports the readiness of the user's own facility and returns the facility as it now stands.
     * Re-sending an unchanged status is meaningful: it tells referring facilities it is still current.
     */
    void updateReadiness(@NonNull String facilityId,
                         @NonNull Map<ReadinessResource, ReadinessStatus> statuses,
                         @NonNull ResultCallback<Facility> callback);
}
