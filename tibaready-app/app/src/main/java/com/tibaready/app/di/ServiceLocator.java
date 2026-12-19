package com.tibaready.app.di;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.tibaready.app.BuildConfig;
import com.tibaready.app.data.demo.DemoBackend;
import com.tibaready.app.data.remote.ApiBackend;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.FacilityRepository;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.data.repo.ReferralExtractor;
import com.tibaready.app.data.repo.ReferralRepository;
import com.tibaready.app.data.repo.ReferralTracker;
import com.tibaready.app.data.session.SecureStore;
import com.tibaready.app.data.session.SessionManager;
import com.tibaready.app.notify.ReferralAlerts;

import java.util.concurrent.Executor;

/**
 * The app's object graph, built once at start-up. Screens depend on the repository interfaces
 * exposed here and never on whether the backend API or the demo implementation is behind them.
 */
public final class ServiceLocator {

    private static volatile ServiceLocator instance;

    /** True when the build has no API URL configured and runs on sample data. */
    public final boolean demoMode;
    public final SessionManager sessions;
    public final DataChangeBus bus;
    public final AuthRepository auth;
    public final ReferralRepository referrals;
    public final FacilityRepository facilities;
    public final NoteStructurer notes;
    public final ReferralExtractor capture;
    public final ReferralAlerts alerts;

    private ServiceLocator(@NonNull Context app) {
        Executor mainExecutor = ContextCompat.getMainExecutor(app);
        String url = BuildConfig.API_BASE_URL;

        demoMode = url.isEmpty();
        bus = new DataChangeBus(mainExecutor);
        if (demoMode) {
            sessions = new SessionManager(null, mainExecutor);
            DemoBackend demo = new DemoBackend(sessions, bus);
            auth = demo.auth;
            referrals = demo.referralRepository;
            facilities = demo.facilityRepository;
            notes = demo.notes;
            capture = demo.capture;
        } else {
            sessions = new SessionManager(new SecureStore(app), mainExecutor);
            ApiBackend backend = new ApiBackend(url, sessions, bus, new ReferralTracker(), BuildConfig.DEBUG);
            auth = backend.auth;
            referrals = backend.referrals;
            facilities = backend.facilities;
            notes = backend.notes;
            capture = backend.capture;
        }
        alerts = new ReferralAlerts(app, sessions);
        bus.addListener(alerts);
    }

    public static void init(@NonNull Context context) {
        if (instance == null) {
            synchronized (ServiceLocator.class) {
                if (instance == null) {
                    instance = new ServiceLocator(context.getApplicationContext());
                }
            }
        }
    }

    @NonNull
    public static ServiceLocator get() {
        ServiceLocator current = instance;
        if (current == null) {
            throw new IllegalStateException("ServiceLocator.init() must be called from Application.onCreate()");
        }
        return current;
    }
}
