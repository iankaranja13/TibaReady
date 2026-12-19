package com.tibaready.app.ui.common;

import android.content.Context;

import androidx.annotation.NonNull;

import com.tibaready.app.R;
import com.tibaready.app.core.AppError;

/** Turns an {@link AppError} into a sentence that tells the clinician what happened and what to do. */
public final class ErrorText {

    private ErrorText() {
    }

    @NonNull
    public static String of(@NonNull Context context, @NonNull AppError error) {
        if (error.getDetail() != null) {
            return error.getDetail();
        }
        switch (error.getKind()) {
            case NETWORK:
                return context.getString(R.string.error_network);
            case UNAUTHORIZED:
                return context.getString(R.string.error_session);
            case FORBIDDEN:
                return context.getString(R.string.error_forbidden);
            case ACCOUNT_NOT_SET_UP:
                return context.getString(R.string.error_account_not_set_up);
            case NOT_FOUND:
                return context.getString(R.string.error_not_found);
            case CONFLICT:
                return context.getString(R.string.error_conflict);
            case VALIDATION:
                return context.getString(R.string.error_validation);
            case RATE_LIMITED:
                return context.getString(R.string.error_rate_limited);
            case UNAVAILABLE:
                return context.getString(R.string.error_unavailable);
            case SERVER:
                return context.getString(R.string.error_server);
            default:
                return context.getString(R.string.error_unknown);
        }
    }
}
