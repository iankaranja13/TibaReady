package com.tibaready.app.data.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.tibaready.app.data.model.Profile;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Holds who is signed in. A user counts as signed in once both their tokens and their staff
 * profile (role and facility) are known; tokens alone are not enough to use the app.
 */
public final class SessionManager {

    public interface Listener {
        default void onSignedIn(@NonNull Profile profile) {
        }

        /** @param expired true when the session ended because it could no longer be refreshed */
        default void onSignedOut(boolean expired) {
        }
    }

    private static final String KEY_SESSION = "session";
    private static final String KEY_PROFILE = "profile";

    @Nullable private final KeyValueStore store;
    private final Executor mainExecutor;
    private final Gson gson = new Gson();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    @Nullable private volatile Session session;
    @Nullable private volatile Profile profile;

    /** @param store where to persist the session, or null to keep it in memory only (demo mode) */
    public SessionManager(@Nullable KeyValueStore store, @NonNull Executor mainExecutor) {
        this.store = store;
        this.mainExecutor = mainExecutor;
        if (store != null) {
            this.session = read(KEY_SESSION, Session.class);
            this.profile = read(KEY_PROFILE, Profile.class);
            if (this.session == null || this.profile == null) {
                // Half a session is no session.
                this.session = null;
                this.profile = null;
            }
        }
    }

    public boolean isSignedIn() {
        return profile != null;
    }

    @Nullable
    public Session getSession() {
        return session;
    }

    @Nullable
    public Profile getProfile() {
        return profile;
    }

    public synchronized void setSession(@NonNull Session session) {
        this.session = session;
        if (store != null) {
            store.put(KEY_SESSION, gson.toJson(session));
        }
    }

    /** Sets or updates the staff profile. The first profile after sign-in announces the session. */
    public synchronized void setProfile(@NonNull Profile profile) {
        boolean wasSignedIn = this.profile != null;
        this.profile = profile;
        if (store != null) {
            store.put(KEY_PROFILE, gson.toJson(profile));
        }
        if (!wasSignedIn) {
            mainExecutor.execute(() -> {
                for (Listener listener : listeners) {
                    listener.onSignedIn(profile);
                }
            });
        }
    }

    /** Ends the session on this device and tells listeners why. */
    public synchronized void signOut(boolean expired) {
        boolean wasSignedIn = this.profile != null;
        this.session = null;
        this.profile = null;
        if (store != null) {
            store.remove(KEY_SESSION);
            store.remove(KEY_PROFILE);
        }
        if (wasSignedIn) {
            mainExecutor.execute(() -> {
                for (Listener listener : listeners) {
                    listener.onSignedOut(expired);
                }
            });
        }
    }

    public void addListener(@NonNull Listener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    @Nullable
    private <T> T read(@NonNull String key, @NonNull Class<T> type) {
        String json = store != null ? store.get(key) : null;
        if (json == null) {
            return null;
        }
        try {
            return gson.fromJson(json, type);
        } catch (JsonSyntaxException e) {
            return null;
        }
    }
}
