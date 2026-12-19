package com.tibaready.app.ui.common;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.R;

/**
 * Opens the phone's dialer with a facility's number. A phone call remains the fallback whenever
 * data is slow or a facility has not responded, so it is one tap away wherever a facility is shown.
 */
public final class PhoneDialer {

    private PhoneDialer() {
    }

    public static boolean hasNumber(@Nullable String phone) {
        return phone != null && !phone.trim().isEmpty();
    }

    public static void dial(@NonNull Context context, @Nullable String phone) {
        if (!hasNumber(phone)) {
            Toast.makeText(context, R.string.call_no_number, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            context.startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone.trim(), null)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, context.getString(R.string.call_no_dialer, phone), Toast.LENGTH_LONG).show();
        }
    }
}
