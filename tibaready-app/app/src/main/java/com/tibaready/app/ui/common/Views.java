package com.tibaready.app.ui.common;

import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;

public final class Views {

    private Views() {
    }

    /** Scrolls whatever contains {@code target} so that it is on screen, once layout has settled. */
    public static void bringIntoView(@NonNull View target) {
        target.post(() -> {
            if (target.isAttachedToWindow()) {
                target.requestRectangleOnScreen(new Rect(0, 0, target.getWidth(), target.getHeight()), false);
            }
        });
    }
}
