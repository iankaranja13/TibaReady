package com.tibaready.app.ui.common;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Helpers for reading form fields. */
public final class Inputs {

    public interface OnText {
        void onText(@NonNull String text);
    }

    private Inputs() {
    }

    /** Calls {@code listener} with the field's trimmed text after every change. */
    public static void onChange(@NonNull EditText field, @NonNull OnText listener) {
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                listener.onText(s == null ? "" : s.toString().trim());
            }
        });
    }

    /** Null for blank or unparseable input, so an empty field never becomes a zero. */
    @Nullable
    public static Integer parseInt(@NonNull String text) {
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Accepts a decimal comma as well as a point. */
    @Nullable
    public static Double parseDecimal(@NonNull String text) {
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @NonNull
    public static String text(@Nullable Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
