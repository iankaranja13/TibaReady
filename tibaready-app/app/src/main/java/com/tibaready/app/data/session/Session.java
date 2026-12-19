package com.tibaready.app.data.session;

/** Auth tokens for the signed-in user. Persisted only through {@link SecureStore}. */
public class Session {

    public String accessToken;
    public String refreshToken;
    public long expiresAtEpochSeconds;
    public String userId;
    public String email;

    public boolean expiresWithin(long seconds, long nowEpochSeconds) {
        return expiresAtEpochSeconds - nowEpochSeconds <= seconds;
    }
}
