package com.tibaready.app.ui.common;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Edge-to-edge layout for a screen built as: root (content) with an optional bar pinned to the
 * bottom. The root is padded past the status bar and display cutout. At the bottom, the bar's own
 * background extends under the navigation bar while its content stays above it; when the keyboard
 * is open the whole layout lifts above the keyboard instead.
 *
 * <p>After showing or hiding the bottom bar, call {@link #refresh(View)}.
 */
public final class EdgeInsets {

    private EdgeInsets() {
    }

    /**
     * @param bottomBar the view pinned to the bottom edge (bottom navigation, action bar), or null
     */
    public static void apply(@NonNull View root, @Nullable View bottomBar) {
        final int barPaddingBottom = bottomBar != null ? bottomBar.getPaddingBottom() : 0;
        if (bottomBar != null) {
            // Material's bottom navigation installs its own inset handling; this replaces it so
            // the two do not both add padding.
            ViewCompat.setOnApplyWindowInsetsListener(bottomBar, null);
        }
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            boolean keyboardOpen = windowInsets.isVisible(WindowInsetsCompat.Type.ime())
                    && keyboard.bottom > bars.bottom;

            // A hidden bar cannot cover the navigation bar, so the root has to make the room itself.
            boolean barShown = bottomBar != null && bottomBar.getVisibility() == View.VISIBLE;
            int rootBottom;
            if (keyboardOpen) {
                rootBottom = keyboard.bottom;
            } else {
                rootBottom = barShown ? 0 : bars.bottom;
            }
            view.setPadding(bars.left, bars.top, bars.right, rootBottom);
            if (bottomBar != null) {
                bottomBar.setPadding(bottomBar.getPaddingLeft(), bottomBar.getPaddingTop(),
                        bottomBar.getPaddingRight(), barPaddingBottom + (keyboardOpen ? 0 : bars.bottom));
            }
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }

    /** Re-applies the insets after the bottom bar's visibility changed. */
    public static void refresh(@NonNull View root) {
        ViewCompat.requestApplyInsets(root);
    }
}
