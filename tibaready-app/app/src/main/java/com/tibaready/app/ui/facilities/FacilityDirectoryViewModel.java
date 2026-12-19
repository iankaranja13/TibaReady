package com.tibaready.app.ui.facilities;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.UiState;

import java.util.List;

/** Every facility in the county that receives referrals, with its latest reported readiness. */
public class FacilityDirectoryViewModel extends ViewModel implements DataChangeBus.Listener {

    private final ServiceLocator services = ServiceLocator.get();
    private final MutableLiveData<UiState<List<Facility>>> state = new MutableLiveData<>(UiState.loading(null));
    private final MutableLiveData<String> query = new MutableLiveData<>("");
    private boolean loading;

    public FacilityDirectoryViewModel() {
        services.bus.addListener(this);
        refresh();
    }

    public LiveData<UiState<List<Facility>>> getState() {
        return state;
    }

    public LiveData<String> getQuery() {
        return query;
    }

    public void setQuery(@NonNull String value) {
        if (!value.equals(query.getValue())) {
            query.setValue(value);
        }
    }

    public void refresh() {
        if (loading) {
            return;
        }
        loading = true;
        UiState<List<Facility>> current = state.getValue();
        List<Facility> previous = current != null ? current.data : null;
        state.setValue(UiState.loading(previous));
        services.facilities.listReceivingFacilities(result -> {
            loading = false;
            if (result.isSuccess() && result.getData() != null) {
                state.setValue(UiState.success(result.getData()));
            } else {
                state.setValue(UiState.error(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN), previous));
            }
        });
    }

    @Override
    public void onReadinessChanged(@NonNull String facilityId) {
        refresh();
    }

    @Override
    protected void onCleared() {
        services.bus.removeListener(this);
    }
}
