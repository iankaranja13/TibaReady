package com.tibaready.app.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Outcome of a repository operation: either data or an {@link AppError}, never both. */
public final class Result<T> {

    @Nullable private final T data;
    @Nullable private final AppError error;

    private Result(@Nullable T data, @Nullable AppError error) {
        this.data = data;
        this.error = error;
    }

    public static <T> Result<T> success(@Nullable T data) {
        return new Result<>(data, null);
    }

    public static <T> Result<T> failure(@NonNull AppError error) {
        return new Result<>(null, error);
    }

    public boolean isSuccess() {
        return error == null;
    }

    public T getData() {
        return data;
    }

    public AppError getError() {
        return error;
    }
}
