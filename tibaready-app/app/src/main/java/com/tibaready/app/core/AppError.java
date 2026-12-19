package com.tibaready.app.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * A failure the UI can explain to a clinician. {@link #getDetail()} is only set when the backend
 * supplied a message that is safe and meaningful to show as-is (for example a business rule such as
 * "This referral has already been accepted").
 */
public final class AppError {

    public enum Kind {
        /** No connection, timeout, DNS failure. */
        NETWORK,
        /** Wrong credentials or an expired session. */
        UNAUTHORIZED,
        FORBIDDEN,
        /** The login is valid but no administrator has linked it to a facility and role yet. */
        ACCOUNT_NOT_SET_UP,
        NOT_FOUND,
        /** The record changed underneath the user, e.g. someone else already responded. */
        CONFLICT,
        VALIDATION,
        RATE_LIMITED,
        /** A dependency (such as the AI service) is temporarily unavailable. */
        UNAVAILABLE,
        SERVER,
        UNKNOWN
    }

    @NonNull private final Kind kind;
    @Nullable private final String detail;

    public AppError(@NonNull Kind kind, @Nullable String detail) {
        this.kind = kind;
        this.detail = detail;
    }

    public static AppError of(@NonNull Kind kind) {
        return new AppError(kind, null);
    }

    @NonNull
    public Kind getKind() {
        return kind;
    }

    @Nullable
    public String getDetail() {
        return detail;
    }

    @NonNull
    @Override
    public String toString() {
        return "AppError{" + kind + (detail != null ? ", " + detail : "") + '}';
    }
}
