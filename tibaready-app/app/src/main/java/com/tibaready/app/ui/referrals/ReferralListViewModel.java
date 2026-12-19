package com.tibaready.app.ui.referrals;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.ReferralFilter;
import com.tibaready.app.ui.common.Event;
import com.tibaready.app.ui.common.UiState;

import java.util.List;

/**
 * The facility's referrals. Reloads when this device changes a referral and on a timer while the
 * list is on screen. Each reload is also what detects changes made at other facilities.
 */
public class ReferralListViewModel extends ViewModel implements DataChangeBus.Listener {

    private final ServiceLocator services = ServiceLocator.get();

    private final MutableLiveData<UiState<List<Referral>>> state = new MutableLiveData<>(UiState.loading(null));
    private final MutableLiveData<ReferralFilter> filter = new MutableLiveData<>();
    private final MutableLiveData<Event<AppError>> refreshError = new MutableLiveData<>();

    private boolean loading;
    private boolean reloadWhenDone;

    public ReferralListViewModel() {
        services.bus.addListener(this);
        refresh(false);
    }

    public LiveData<UiState<List<Referral>>> getState() {
        return state;
    }

    public LiveData<ReferralFilter> getFilter() {
        return filter;
    }

    /** Fires only for refreshes the user asked for; background refresh failures stay quiet. */
    public LiveData<Event<AppError>> getRefreshError() {
        return refreshError;
    }

    public void setFilter(@NonNull ReferralFilter value) {
        if (filter.getValue() != value) {
            filter.setValue(value);
        }
    }

    public void refresh(boolean userInitiated) {
        if (loading) {
            reloadWhenDone = true;
            return;
        }
        loading = true;
        UiState<List<Referral>> current = state.getValue();
        List<Referral> previous = current != null ? current.data : null;
        state.setValue(UiState.loading(previous));
        services.referrals.listReferrals(result -> {
            loading = false;
            if (result.isSuccess()) {
                state.setValue(UiState.success(result.getData()));
            } else {
                state.setValue(UiState.error(result.getError(), previous));
                if (userInitiated) {
                    refreshError.setValue(new Event<>(result.getError()));
                }
            }
            if (reloadWhenDone) {
                reloadWhenDone = false;
                refresh(false);
            }
        });
    }

    @Override
    public void onReferralChanged(@NonNull ReferralChange change) {
        // Changes found by a reload are already in the list that reload delivered.
        if (change.local) {
            refresh(false);
        }
    }

    @Override
    protected void onCleared() {
        services.bus.removeListener(this);
    }
}
