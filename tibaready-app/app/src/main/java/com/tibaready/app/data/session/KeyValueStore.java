package com.tibaready.app.data.session;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Minimal persistent string storage, so session handling can be tested without Android. */
public interface KeyValueStore {

    void put(@NonNull String name, @NonNull String value);

    @Nullable
    String get(@NonNull String name);

    void remove(@NonNull String name);
}
