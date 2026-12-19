package com.tibaready.app.ui.common;

import androidx.annotation.Nullable;

/** A value to act on once (navigate, show a message), even if the screen is recreated. */
public final class Event<T> {

    private final T content;
    private boolean handled;

    public Event(T content) {
        this.content = content;
    }

    /** Returns the content the first time it is asked for, then null. */
    @Nullable
    public T consume() {
        if (handled) {
            return null;
        }
        handled = true;
        return content;
    }
}
