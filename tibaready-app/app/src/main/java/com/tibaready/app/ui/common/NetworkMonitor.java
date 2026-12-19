package com.tibaready.app.ui.common;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;

/** True while the device has a default network. Drives the "offline" banner. */
public final class NetworkMonitor extends LiveData<Boolean> {

    private final ConnectivityManager connectivity;

    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            postValue(true);
        }

        @Override
        public void onLost(@NonNull Network network) {
            // Another network may already have taken over as the default.
            postValue(connectivity.getActiveNetwork() != null);
        }
    };

    public NetworkMonitor(@NonNull Context context) {
        this.connectivity = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    protected void onActive() {
        setValue(connectivity.getActiveNetwork() != null);
        try {
            connectivity.registerDefaultNetworkCallback(callback);
        } catch (RuntimeException e) {
            // Too many callbacks registered system-wide; the initial value above still applies.
        }
    }

    @Override
    protected void onInactive() {
        try {
            connectivity.unregisterNetworkCallback(callback);
        } catch (RuntimeException e) {
            // Was never registered.
        }
    }
}
