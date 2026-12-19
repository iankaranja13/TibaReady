package com.tibaready.app.ui.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.core.AppError;

/**
 * What a screen should show for one piece of data. Previously loaded data is kept while
 * refreshing and after a failed refresh, so a dropped connection never blanks a referral that
 * was already on screen.
 */
public final class UiState<T> {

    public final boolean loading;
    @Nullable public final T data;
    @Nullable public final AppError error;

    private UiState(boolean loading, @Nullable T data, @Nullable AppError error) {
        this.loading = loading;
        this.data = data;
        this.error = error;
    }

    @NonNull
    public static <T> UiState<T> loading(@Nullable T previous) {
        return new UiState<>(true, previous, null);
    }

    @NonNull
    public static <T> UiState<T> success(@Nullable T data) {
        return new UiState<>(false, data, null);
    }

    @NonNull
    public static <T> UiState<T> error(@NonNull AppError error, @Nullable T previous) {
        return new UiState<>(false, previous, error);
    }
}
