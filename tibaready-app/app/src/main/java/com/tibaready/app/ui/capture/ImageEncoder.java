package com.tibaready.app.ui.capture;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

/**
 * Shrinks a camera photo to what is needed to read handwriting and encodes it for upload. A full
 * camera frame is several megabytes; on a weak connection that is the difference between the form
 * filling in and the nurse giving up.
 */
final class ImageEncoder {

    /** Long edge in pixels. Larger adds upload time without making the text more legible to the model. */
    private static final int MAX_EDGE = 1568;
    private static final int JPEG_QUALITY = 85;

    private ImageEncoder() {
    }

    /** @return the photo as base64 JPEG, upright, or null if the file is not a readable image */
    @Nullable
    static String encode(@NonNull File photo) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(photo.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        // Power-of-two subsampling first, so a 50 MP frame is never held in memory at full size.
        while (Math.max(bounds.outWidth, bounds.outHeight) / (options.inSampleSize * 2) >= MAX_EDGE) {
            options.inSampleSize *= 2;
        }
        Bitmap bitmap = BitmapFactory.decodeFile(photo.getPath(), options);
        if (bitmap == null) {
            return null;
        }

        Matrix matrix = new Matrix();
        float scale = (float) MAX_EDGE / Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (scale < 1f) {
            matrix.postScale(scale, scale);
        }
        int rotation = rotationOf(photo);
        if (rotation != 0) {
            matrix.postRotate(rotation);
        }
        if (!matrix.isIdentity()) {
            Bitmap adjusted = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (adjusted != bitmap) {
                bitmap.recycle();
                bitmap = adjusted;
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
        bitmap.recycle();
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    /** Cameras often store the frame sideways and record the turn in metadata. */
    private static int rotationOf(@NonNull File photo) {
        try {
            int orientation = new ExifInterface(photo.getPath())
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException e) {
            return 0;
        }
    }
}
