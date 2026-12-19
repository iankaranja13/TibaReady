package com.tibaready.app.core;

import androidx.annotation.NonNull;

/** Receives the outcome of an asynchronous repository call. On Android it is invoked on the main thread. */
public interface ResultCallback<T> {
    void onResult(@NonNull Result<T> result);
}
