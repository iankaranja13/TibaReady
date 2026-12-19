package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Fan-out of "something changed" signals to whoever is on screen. Changes found by re-reading
 * the server and changes made on this device both publish here; screens respond by re-reading
 * from the repository, so the bus never has to carry a complete, trustworthy copy of the data.
 */
public final class DataChangeBus {

    public interface Listener {
        default void onReferralChanged(@NonNull ReferralChange change) {
        }

        default void onReadinessChanged(@NonNull String facilityId) {
        }
    }

    private final Executor mainExecutor;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    public DataChangeBus(@NonNull Executor mainExecutor) {
        this.mainExecutor = mainExecutor;
    }

    public void addListener(@NonNull Listener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public void publishReferralChange(@NonNull ReferralChange change) {
        mainExecutor.execute(() -> {
            for (Listener listener : listeners) {
                listener.onReferralChanged(change);
            }
        });
    }

    public void publishReadinessChange(@NonNull String facilityId) {
        mainExecutor.execute(() -> {
            for (Listener listener : listeners) {
                listener.onReadinessChanged(facilityId);
            }
        });
    }
}
