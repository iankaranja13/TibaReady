package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.remote.ApiModels.MatchResponse;
import com.tibaready.app.data.remote.ApiModels.Page;
import com.tibaready.app.data.remote.ApiModels.ReadinessBody;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.FacilityRepository;
import com.tibaready.app.data.session.SessionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

final class ApiFacilityRepository implements FacilityRepository {

    private static final int MAX_PAGES = 4;

    private final TibaApi api;
    private final SessionManager sessions;
    private final DataChangeBus bus;

    ApiFacilityRepository(@NonNull TibaApi api, @NonNull SessionManager sessions, @NonNull DataChangeBus bus) {
        this.api = api;
        this.sessions = sessions;
        this.bus = bus;
    }

    @Override
    public void listReceivingFacilities(@NonNull ResultCallback<List<Facility>> callback) {
        loadPage(1, new ArrayList<>(), callback);
    }

    private void loadPage(int page, @NonNull List<Facility> soFar,
                          @NonNull ResultCallback<List<Facility>> callback) {
        Calls.enqueue(api.facilities(Boolean.TRUE, Facility.STATUS_ACTIVE, page), result -> {
            if (!result.isSuccess()) {
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            Page<Facility> body = result.getData();
            if (body != null && body.results != null) {
                soFar.addAll(body.results);
            }
            if (body != null && body.next != null && page < MAX_PAGES) {
                loadPage(page + 1, soFar, callback);
                return;
            }
            Profile profile = sessions.getProfile();
            String ownId = profile != null ? profile.facilityId : null;
            List<String> ids = new ArrayList<>();
            for (Facility facility : soFar) {
                if (facility.id != null && !facility.id.equals(ownId)) {
                    ids.add(facility.id);
                }
            }
            loadDetails(ids.iterator(), new ArrayList<>(), callback);
        });
    }

    /**
     * The list endpoint carries no capabilities or readiness, so each facility is read in turn.
     * A county has a handful of receiving facilities, and one at a time keeps a weak connection
     * from being flooded. A facility that fails to load is skipped rather than failing the list.
     */
    private void loadDetails(@NonNull Iterator<String> ids, @NonNull List<Facility> loaded,
                             @NonNull ResultCallback<List<Facility>> callback) {
        if (!ids.hasNext()) {
            Collections.sort(loaded, (a, b) -> String.valueOf(a.name).compareToIgnoreCase(String.valueOf(b.name)));
            callback.onResult(Result.success(loaded));
            return;
        }
        Calls.enqueue(api.facility(ids.next()), result -> {
            if (result.isSuccess() && result.getData() != null) {
                loaded.add(result.getData());
            } else if (!result.isSuccess() && loaded.isEmpty() && !ids.hasNext()) {
                // Nothing at all could be read: report why instead of showing an empty directory.
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            loadDetails(ids, loaded, callback);
        });
    }

    @Override
    public void getFacility(@NonNull String id, @NonNull ResultCallback<Facility> callback) {
        Calls.enqueue(api.facility(id), callback);
    }

    @Override
    public void matchFacilities(@NonNull List<String> capabilityKeys, @Nullable String emergencyCategory,
                                boolean allowLimited, @NonNull ResultCallback<List<FacilityMatch>> callback) {
        StringBuilder joined = new StringBuilder();
        for (String key : capabilityKeys) {
            if (joined.length() > 0) {
                joined.append(',');
            }
            joined.append(key);
        }
        Calls.enqueue(api.match(joined.toString(), emergencyCategory, allowLimited ? "true" : null), result -> {
            if (!result.isSuccess()) {
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            MatchResponse body = result.getData();
            List<FacilityMatch> matches = body != null && body.results != null
                    ? body.results : new ArrayList<>();
            callback.onResult(Result.success(matches));
        });
    }

    @Override
    public void updateReadiness(@NonNull String facilityId,
                                @NonNull Map<ReadinessResource, ReadinessStatus> statuses,
                                @NonNull ResultCallback<Facility> callback) {
        List<Map.Entry<ReadinessResource, ReadinessStatus>> entries = new ArrayList<>(statuses.entrySet());
        sendNext(facilityId, entries.iterator(), callback);
    }

    /** The endpoint takes one resource per call. They are sent in order and stop at the first failure. */
    private void sendNext(@NonNull String facilityId,
                          @NonNull Iterator<Map.Entry<ReadinessResource, ReadinessStatus>> remaining,
                          @NonNull ResultCallback<Facility> callback) {
        if (!remaining.hasNext()) {
            Calls.enqueue(api.facility(facilityId), result -> {
                if (result.isSuccess() && result.getData() != null) {
                    Profile profile = sessions.getProfile();
                    if (profile != null && facilityId.equals(profile.facilityId)) {
                        profile.homeFacility = result.getData();
                        sessions.setProfile(profile);
                    }
                    bus.publishReadinessChange(facilityId);
                }
                callback.onResult(result);
            });
            return;
        }
        Map.Entry<ReadinessResource, ReadinessStatus> entry = remaining.next();
        Calls.enqueue(api.setReadiness(facilityId, new ReadinessBody(entry.getKey().key, entry.getValue().key)),
                result -> {
                    if (result.getData() != null) {
                        result.getData().close();
                    }
                    if (!result.isSuccess()) {
                        // Earlier resources in this batch were saved; the screen re-reads to show
                        // exactly what the server now holds.
                        callback.onResult(Result.failure(result.getError()));
                        return;
                    }
                    sendNext(facilityId, remaining, callback);
                });
    }
}
