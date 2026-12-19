package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tibaready.app.data.remote.ApiModels.RefreshBody;
import com.tibaready.app.data.remote.ApiModels.RefreshResponse;
import com.tibaready.app.data.session.Session;
import com.tibaready.app.data.session.SessionManager;

import java.io.IOException;

import okio.ByteString;
import retrofit2.Response;

/**
 * Keeps the access token usable. The backend issues a short-lived access token and a longer-lived
 * refresh token; when the refresh token itself lapses the user has to sign in again. Refreshes
 * are serialised so that several requests failing at once result in exactly one refresh.
 */
public final class TokenManager {

    /** Refresh this long before expiry, so a request never leaves with a token about to lapse. */
    private static final long REFRESH_MARGIN_SECONDS = 60;
    /** Assumed lifetime when a token's expiry cannot be read. A rejected token is refreshed anyway. */
    private static final long FALLBACK_LIFETIME_SECONDS = 5 * 60;

    private final SessionManager sessions;
    private final TibaApi api;

    TokenManager(@NonNull SessionManager sessions, @NonNull TibaApi api) {
        this.sessions = sessions;
        this.api = api;
    }

    @Nullable
    public String currentAccessToken() {
        Session session = sessions.getSession();
        return session != null ? session.accessToken : null;
    }

    /**
     * Returns an access token that is not about to expire, refreshing first if needed.
     * Blocks on the network: never call from the main thread.
     */
    @Nullable
    public String freshAccessTokenBlocking() {
        Session session = sessions.getSession();
        if (session == null) {
            return null;
        }
        if (!session.expiresWithin(REFRESH_MARGIN_SECONDS, System.currentTimeMillis() / 1000)) {
            return session.accessToken;
        }
        String refreshed = refreshBlocking(session.accessToken);
        return refreshed != null ? refreshed : currentAccessToken();
    }

    /**
     * Exchanges the refresh token for a new access token.
     *
     * @param failedToken the access token that was rejected, or null to force a refresh. If the
     *                    stored token already differs, another thread has refreshed and its
     *                    result is returned without a second network call.
     * @return the new access token, or null if the refresh did not succeed
     */
    @Nullable
    public synchronized String refreshBlocking(@Nullable String failedToken) {
        Session current = sessions.getSession();
        if (current == null || current.refreshToken == null) {
            return null;
        }
        if (failedToken != null && !failedToken.equals(current.accessToken)) {
            return current.accessToken;
        }
        try {
            Response<RefreshResponse> response = api.refresh(new RefreshBody(current.refreshToken)).execute();
            RefreshResponse body = response.body();
            if (response.isSuccessful() && body != null && body.access != null) {
                Session next = newSession(body.access,
                        body.refresh != null ? body.refresh : current.refreshToken,
                        current.userId, current.email);
                sessions.setSession(next);
                return next.accessToken;
            }
            int code = response.code();
            if (code == 400 || code == 401 || code == 403) {
                // The refresh token has expired or the account was disabled.
                sessions.signOut(true);
            }
            return null;
        } catch (IOException e) {
            // Offline is not a reason to sign anyone out; the next request will try again.
            return null;
        }
    }

    @NonNull
    static Session newSession(@NonNull String access, @Nullable String refresh,
                              @Nullable String userId, @Nullable String email) {
        Session session = new Session();
        session.accessToken = access;
        session.refreshToken = refresh;
        Long expiry = expiryEpochSeconds(access);
        session.expiresAtEpochSeconds = expiry != null
                ? expiry
                : System.currentTimeMillis() / 1000 + FALLBACK_LIFETIME_SECONDS;
        session.userId = userId;
        session.email = email;
        return session;
    }

    /**
     * Reads the {@code exp} claim of a JWT. The token is not verified here: that is the server's
     * job. The value is only used to decide when to refresh ahead of time.
     */
    @Nullable
    static Long expiryEpochSeconds(@Nullable String jwt) {
        if (jwt == null) {
            return null;
        }
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        try {
            ByteString payload = ByteString.decodeBase64(parts[1]);
            if (payload == null) {
                return null;
            }
            JsonElement json = JsonParser.parseString(payload.utf8());
            if (!json.isJsonObject()) {
                return null;
            }
            JsonObject object = json.getAsJsonObject();
            JsonElement exp = object.get("exp");
            return exp != null && exp.isJsonPrimitive() ? exp.getAsLong() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
