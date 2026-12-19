package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Observations;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDecision;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.remote.ApiModels.DecisionBody;
import com.tibaready.app.data.remote.ApiModels.Page;
import com.tibaready.app.data.remote.ApiModels.ReferralBody;
import com.tibaready.app.data.remote.ApiModels.RerouteBody;
import com.tibaready.app.data.remote.ApiModels.StatusBody;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.data.repo.ReferralRepository;
import com.tibaready.app.data.repo.ReferralTracker;
import com.tibaready.app.data.session.SessionManager;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;

final class ApiReferralRepository implements ReferralRepository {

    /** The list is paged by the server (25 a page). Four pages cover everything a shift works on. */
    static final int MAX_PAGES = 4;

    private final TibaApi api;
    private final SessionManager sessions;
    private final DataChangeBus bus;
    private final ReferralTracker tracker;

    ApiReferralRepository(@NonNull TibaApi api, @NonNull SessionManager sessions,
                          @NonNull DataChangeBus bus, @NonNull ReferralTracker tracker) {
        this.api = api;
        this.sessions = sessions;
        this.bus = bus;
        this.tracker = tracker;
    }

    @Override
    public void listReferrals(@NonNull ResultCallback<List<Referral>> callback) {
        loadPage(1, new ArrayList<>(), callback);
    }

    private void loadPage(int page, @NonNull List<Referral> soFar,
                          @NonNull ResultCallback<List<Referral>> callback) {
        Calls.enqueue(api.referrals(page), result -> {
            if (!result.isSuccess()) {
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            Page<Referral> body = result.getData();
            if (body != null && body.results != null) {
                soFar.addAll(body.results);
            }
            if (body != null && body.next != null && page < MAX_PAGES) {
                loadPage(page + 1, soFar, callback);
                return;
            }
            // Whatever moved since the last read was done by someone else: tell the rest of the app.
            for (ReferralChange change : tracker.observe(soFar)) {
                bus.publishReferralChange(change);
            }
            callback.onResult(Result.success(soFar));
        });
    }

    @Override
    public void getReferral(@NonNull String id, @NonNull ResultCallback<Referral> callback) {
        Calls.enqueue(api.referral(id), callback);
    }

    @Override
    public void createReferral(@NonNull ReferralDraft draft, @NonNull ResultCallback<Referral> callback) {
        Profile profile = sessions.getProfile();
        if (profile == null || profile.facilityId == null) {
            callback.onResult(Result.failure(AppError.of(AppError.Kind.UNAUTHORIZED)));
            return;
        }
        mutate(api.createReferral(toBody(draft, profile.facilityId)), ReferralChange.Type.CREATED, callback);
    }

    @NonNull
    static ReferralBody toBody(@NonNull ReferralDraft draft, @NonNull String referringFacilityId) {
        ReferralBody body = new ReferralBody();
        body.patientReference = trim(draft.patientReference);
        body.referringFacility = referringFacilityId;
        body.receivingFacility = draft.receivingFacilityId;
        body.emergencyCategory = draft.emergencyType;
        body.originalNotes = trim(draft.clinicalNotes);
        body.interventionsDocumented = trim(draft.interventions);
        body.clinicalObservations = Observations.fromDraft(draft);
        body.requiredResources = new ArrayList<>(draft.requiredResources);
        // The AI summary is only ever attached after the clinician has read it and chosen to.
        body.aiStructuredNotes = draft.structuredNote;
        body.clinicianConfirmed = draft.structuredNote != null;
        return body;
    }

    @Override
    public void accept(@NonNull String id, @Nullable String note, @NonNull ResultCallback<Referral> callback) {
        mutate(api.decide(id, new DecisionBody(ReferralDecision.ACCEPTED, trim(note), null)),
                ReferralChange.Type.UPDATED, callback);
    }

    @Override
    public void decline(@NonNull String id, @NonNull String reasonKey, @NonNull String reasonText,
                        @NonNull ResultCallback<Referral> callback) {
        mutate(api.decide(id, new DecisionBody(ReferralDecision.DECLINED, trim(reasonText), reasonKey)),
                ReferralChange.Type.UPDATED, callback);
    }

    @Override
    public void updateStatus(@NonNull String id, @NonNull ReferralStatus status, @Nullable String note,
                             @NonNull ResultCallback<Referral> callback) {
        mutate(api.setStatus(id, new StatusBody(status.key, trim(note), null)),
                ReferralChange.Type.UPDATED, callback);
    }

    @Override
    public void escalate(@NonNull String id, @NonNull EscalationReason reason, @Nullable String note,
                         @NonNull ResultCallback<Referral> callback) {
        mutate(api.setStatus(id, new StatusBody(ReferralStatus.ESCALATED.key, trim(note), reason.key)),
                ReferralChange.Type.UPDATED, callback);
    }

    @Override
    public void reroute(@NonNull String id, @NonNull String receivingFacilityId,
                        @NonNull ResultCallback<Referral> callback) {
        mutate(api.reroute(id, new RerouteBody(receivingFacilityId)), ReferralChange.Type.UPDATED, callback);
    }

    private void mutate(@NonNull Call<Referral> call, @NonNull ReferralChange.Type type,
                        @NonNull ResultCallback<Referral> callback) {
        Calls.enqueue(call, result -> {
            Referral referral = result.getData();
            if (result.isSuccess() && referral != null) {
                tracker.recordLocal(referral);
                bus.publishReferralChange(new ReferralChange(type, referral, true));
            }
            callback.onResult(result);
        });
    }

    @NonNull
    private static String trim(@Nullable String text) {
        return text == null ? "" : text.trim();
    }
}
