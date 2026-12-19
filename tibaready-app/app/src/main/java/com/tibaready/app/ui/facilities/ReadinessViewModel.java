package com.tibaready.app.ui.facilities;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessCell;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.Event;
import com.tibaready.app.ui.common.UiState;

import java.util.EnumMap;
import java.util.Map;

/**
 * The user's own facility's readiness. Referring facilities are matched against these reports, and
 * a report goes stale after a few hours, so saving re-sends every resource that has a status:
 * that is what tells others it is still current, even when nothing changed.
 */
public class ReadinessViewModel extends ViewModel {

    private final ServiceLocator services = ServiceLocator.get();

    /** What the server last told us. */
    private final MutableLiveData<UiState<Facility>> saved = new MutableLiveData<>(UiState.loading(null));
    /** Bumped whenever the screen should re-read the selections. */
    private final MutableLiveData<Integer> editVersion = new MutableLiveData<>(0);
    private final MutableLiveData<Boolean> saving = new MutableLiveData<>(false);
    private final MutableLiveData<Event<AppError>> saveError = new MutableLiveData<>();
    private final MutableLiveData<Event<Boolean>> savedEvent = new MutableLiveData<>();

    /** The status chosen for each resource on screen. A resource with no entry is not reported. */
    private final Map<ReadinessResource, ReadinessStatus> selection = new EnumMap<>(ReadinessResource.class);
    private boolean dirty;
    private boolean loading;

    public ReadinessViewModel() {
        load();
    }

    public LiveData<UiState<Facility>> getSaved() {
        return saved;
    }

    public LiveData<Integer> getEditVersion() {
        return editVersion;
    }

    public LiveData<Boolean> isSaving() {
        return saving;
    }

    public LiveData<Event<AppError>> getSaveError() {
        return saveError;
    }

    public LiveData<Event<Boolean>> getSavedEvent() {
        return savedEvent;
    }

    @Nullable
    public ReadinessStatus selected(@NonNull ReadinessResource resource) {
        return selection.get(resource);
    }

    public boolean hasSelection() {
        return !selection.isEmpty();
    }

    public boolean isDirty() {
        return dirty;
    }

    /** @param status the chosen status, or null when the choice was cleared */
    public void select(@NonNull ReadinessResource resource, @Nullable ReadinessStatus status) {
        ReadinessStatus previous = selection.get(resource);
        if (previous == status) {
            return;
        }
        if (status == null) {
            selection.remove(resource);
        } else {
            selection.put(resource, status);
        }
        dirty = true;
        bump();
    }

    public void load() {
        Profile me = services.sessions.getProfile();
        if (loading || me == null || me.facilityId == null) {
            return;
        }
        loading = true;
        UiState<Facility> current = saved.getValue();
        Facility previous = current != null ? current.data : null;
        saved.setValue(UiState.loading(previous));
        services.facilities.getFacility(me.facilityId, result -> {
            loading = false;
            if (result.isSuccess() && result.getData() != null) {
                saved.setValue(UiState.success(result.getData()));
                // Unsaved choices win over a background refresh; the user is mid-change.
                if (!dirty) {
                    adopt(result.getData());
                }
            } else {
                saved.setValue(UiState.error(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN), previous));
            }
        });
    }

    public void save() {
        Profile me = services.sessions.getProfile();
        if (me == null || me.facilityId == null || selection.isEmpty()
                || Boolean.TRUE.equals(saving.getValue())) {
            return;
        }
        saving.setValue(true);
        services.facilities.updateReadiness(me.facilityId, new EnumMap<>(selection), result -> {
            saving.setValue(false);
            if (result.isSuccess() && result.getData() != null) {
                saved.setValue(UiState.success(result.getData()));
                dirty = false;
                adopt(result.getData());
                savedEvent.setValue(new Event<>(true));
            } else {
                saveError.setValue(new Event<>(result.getError() != null
                        ? result.getError() : AppError.of(AppError.Kind.UNKNOWN)));
                // Some resources may have been saved before the failure; show what the server holds.
                load();
            }
        });
    }

    /** Starts the selections from what staff last entered, including entries that have gone stale. */
    private void adopt(@NonNull Facility facility) {
        selection.clear();
        for (ReadinessResource resource : ReadinessResource.values()) {
            ReadinessCell cell = facility.cell(resource);
            ReadinessStatus entered = cell != null ? cell.entered() : ReadinessStatus.UNKNOWN;
            if (entered != ReadinessStatus.UNKNOWN) {
                selection.put(resource, entered);
            }
        }
        dirty = false;
        bump();
    }

    private void bump() {
        Integer current = editVersion.getValue();
        editVersion.setValue(current == null ? 1 : current + 1);
    }
}
