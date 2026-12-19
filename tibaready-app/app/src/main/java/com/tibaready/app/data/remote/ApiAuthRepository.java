package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.remote.ApiModels.LoginBody;
import com.tibaready.app.data.remote.ApiModels.LoginResponse;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.data.repo.ReferralTracker;
import com.tibaready.app.data.session.SessionManager;

/**
 * Signs in against the backend. A user is only signed in once three things are known: their
 * tokens, their staff profile, and their own facility (which decides what the app shows them).
 */
final class ApiAuthRepository implements AuthRepository {

    private final TibaApi api;
    private final SessionManager sessions;
    private final ReferralTracker tracker;

    ApiAuthRepository(@NonNull TibaApi api, @NonNull SessionManager sessions, @NonNull ReferralTracker tracker) {
        this.api = api;
        this.sessions = sessions;
        this.tracker = tracker;
    }

    @Override
    public void signIn(@NonNull String email, @NonNull String password, @NonNull ResultCallback<Profile> callback) {
        Calls.enqueue(api.login(new LoginBody(email, password)), result -> {
            LoginResponse body = result.getData();
            if (!result.isSuccess()) {
                callback.onResult(Result.failure(result.getError()));
                return;
            }
            if (body == null || body.access == null) {
                callback.onResult(Result.failure(AppError.of(AppError.Kind.SERVER)));
                return;
            }
            tracker.reset();
            sessions.setSession(TokenManager.newSession(body.access, body.refresh,
                    body.user != null ? body.user.id : null,
                    body.user != null ? body.user.email : email));
            loadProfile(profileResult -> {
                if (!profileResult.isSuccess()) {
                    // Tokens without a usable profile are not a session.
                    sessions.signOut(false);
                }
                callback.onResult(profileResult);
            });
        });
    }

    @Override
    public void signInDemo(@NonNull DemoUser user, @NonNull ResultCallback<Profile> callback) {
        callback.onResult(Result.failure(AppError.of(AppError.Kind.FORBIDDEN)));
    }

    @Override
    public void refreshProfile(@NonNull ResultCallback<Profile> callback) {
        loadProfile(callback);
    }

    @Override
    public void signOut(@NonNull ResultCallback<Void> callback) {
        // The backend keeps no server-side session to end; the tokens are simply discarded.
        tracker.reset();
        sessions.signOut(false);
        callback.onResult(Result.success(null));
    }

    private void loadProfile(@NonNull ResultCallback<Profile> callback) {
        Calls.enqueue(api.me(), meResult -> {
            Profile profile = meResult.getData();
            if (!meResult.isSuccess()) {
                callback.onResult(Result.failure(meResult.getError()));
                return;
            }
            if (profile == null || profile.facilityId == null
                    || (profile.permissions != null && profile.permissions.isCountyUser)) {
                // County staff work in the web console; a facility login with no facility has
                // not been set up yet. Neither can use this app.
                callback.onResult(Result.failure(AppError.of(AppError.Kind.ACCOUNT_NOT_SET_UP)));
                return;
            }
            Calls.enqueue(api.facility(profile.facilityId), facilityResult -> {
                if (!facilityResult.isSuccess() || facilityResult.getData() == null) {
                    AppError error = facilityResult.isSuccess()
                            ? AppError.of(AppError.Kind.SERVER) : facilityResult.getError();
                    if (error.getKind() == AppError.Kind.NOT_FOUND) {
                        error = AppError.of(AppError.Kind.ACCOUNT_NOT_SET_UP);
                    }
                    callback.onResult(Result.failure(error));
                    return;
                }
                profile.homeFacility = facilityResult.getData();
                if (sessions.getSession() != null) {
                    sessions.setProfile(profile);
                }
                callback.onResult(Result.success(profile));
            });
        });
    }
}
