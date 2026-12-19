package com.tibaready.app.ui.detail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.ReferralPolicy;
import com.tibaready.app.ui.common.Event;
import com.tibaready.app.ui.common.UiState;

import java.util.HashMap;
import java.util.Map;

/** One referral with its timeline, and the actions the signed-in user may take on it. */
public class ReferralDetailViewModel extends ViewModel implements DataChangeBus.Listener {

    private final ServiceLocator services = ServiceLocator.get();

    private final MutableLiveData<UiState<Referral>> state = new MutableLiveData<>(UiState.loading(null));
    /** Facility records (level, phone, readiness) for the two ends, keyed by id, as they load. */
    private final MutableLiveData<Map<String, Facility>> facilities = new MutableLiveData<>(new HashMap<>());
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event<AppError>> actionError = new MutableLiveData<>();
    private final MutableLiveData<Event<ReferralPolicy.Action>> actionDone = new MutableLiveData<>();

    private String referralId;
    private boolean loading;

    private interface Transition {
        void run(@NonNull ResultCallback<Referral> callback);
    }

    public void init(@NonNull String id) {
        if (referralId != null) {
            return;
        }
        referralId = id;
        services.bus.addListener(this);
        refresh();
    }

    public LiveData<UiState<Referral>> getState() {
        return state;
    }

    public LiveData<Map<String, Facility>> getFacilities() {
        return facilities;
    }

    public LiveData<Boolean> isBusy() {
        return busy;
    }

    public LiveData<Event<AppError>> getActionError() {
        return actionError;
    }

    public LiveData<Event<ReferralPolicy.Action>> getActionDone() {
        return actionDone;
    }

    @Nullable
    public Referral getReferral() {
        UiState<Referral> current = state.getValue();
        return current != null ? current.data : null;
    }

    @Nullable
    public Facility facility(@Nullable String id) {
        Map<String, Facility> loaded = facilities.getValue();
        return id != null && loaded != null ? loaded.get(id) : null;
    }

    public void refresh() {
        if (loading || referralId == null) {
            return;
        }
        loading = true;
        Referral previous = getReferral();
        state.setValue(UiState.loading(previous));
        services.referrals.getReferral(referralId, result -> {
            loading = false;
            if (result.isSuccess() && result.getData() != null) {
                Referral referral = result.getData();
                state.setValue(UiState.success(referral));
                loadFacility(referral.referringFacilityId, false);
                loadFacility(referral.receivingFacilityId, false);
            } else {
                AppError error = result.getError() != null ? result.getError() : AppError.of(AppError.Kind.NOT_FOUND);
                state.setValue(UiState.error(error, previous));
            }
        });
    }

    /**
     * Facility details are a convenience (the phone number, the level, our own readiness beside
     * the patient's needs). If one cannot be read the referral still shows, without them.
     */
    private void loadFacility(@Nullable String id, boolean force) {
        if (id == null || (!force && facility(id) != null)) {
            return;
        }
        services.facilities.getFacility(id, result -> {
            if (result.isSuccess() && result.getData() != null) {
                Map<String, Facility> next = new HashMap<>();
                if (facilities.getValue() != null) {
                    next.putAll(facilities.getValue());
                }
                next.put(id, result.getData());
                facilities.setValue(next);
            }
        });
    }

    public void accept(@Nullable String note) {
        perform(ReferralPolicy.Action.ACCEPT, callback -> services.referrals.accept(referralId, note, callback));
    }

    public void decline(@NonNull String reasonKey, @NonNull String reasonText) {
        perform(ReferralPolicy.Action.DECLINE,
                callback -> services.referrals.decline(referralId, reasonKey, reasonText, callback));
    }

    public void markTransferred() {
        setStatus(ReferralPolicy.Action.MARK_TRANSFERRED, ReferralStatus.TRANSFERRED);
    }

    public void markInTransit() {
        setStatus(ReferralPolicy.Action.MARK_IN_TRANSIT, ReferralStatus.IN_TRANSIT);
    }

    public void markArrived() {
        setStatus(ReferralPolicy.Action.MARK_ARRIVED, ReferralStatus.ARRIVED);
    }

    public void complete() {
        setStatus(ReferralPolicy.Action.COMPLETE, ReferralStatus.COMPLETED);
    }

    public void escalate(@NonNull EscalationReason reason, @Nullable String note) {
        perform(ReferralPolicy.Action.ESCALATE,
                callback -> services.referrals.escalate(referralId, reason, note, callback));
    }

    private void setStatus(@NonNull ReferralPolicy.Action action, @NonNull ReferralStatus status) {
        perform(action, callback -> services.referrals.updateStatus(referralId, status, null, callback));
    }

    private void perform(@NonNull ReferralPolicy.Action action, @NonNull Transition transition) {
        if (Boolean.TRUE.equals(busy.getValue()) || referralId == null) {
            return;
        }
        busy.setValue(true);
        transition.run(result -> {
            busy.setValue(false);
            if (result.isSuccess() && result.getData() != null) {
                state.setValue(UiState.success(result.getData()));
                actionDone.setValue(new Event<>(action));
            } else {
                AppError error = result.getError() != null ? result.getError() : AppError.of(AppError.Kind.UNKNOWN);
                actionError.setValue(new Event<>(error));
                // The other facility may have acted first. Show what the referral looks like now.
                refresh();
            }
        });
    }

    @Override
    public void onReferralChanged(@NonNull ReferralChange change) {
        // A change made elsewhere (found by a list reload), or by the re-route flow on this device.
        Referral current = getReferral();
        if (referralId != null && referralId.equals(change.referral.id)
                && (current == null || !String.valueOf(current.updatedAt).equals(change.referral.updatedAt))) {
            refresh();
        }
    }

    @Override
    public void onReadinessChanged(@NonNull String facilityId) {
        Profile me = services.sessions.getProfile();
        if (me != null && facilityId.equals(me.facilityId)) {
            loadFacility(facilityId, true);
        }
    }

    @Override
    protected void onCleared() {
        services.bus.removeListener(this);
    }
}
