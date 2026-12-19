package com.tibaready.app.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Timestamp parsing and the short, glanceable time formats used across the app. */
public final class TimeUtil {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private TimeUtil() {
    }

    /** Parses a Postgres/ISO-8601 timestamp such as {@code 2026-12-15T09:21:33.123456+00:00}. */
    @Nullable
    public static Instant parse(@Nullable String iso) {
        if (iso == null || iso.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(iso).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(iso);
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }

    @NonNull
    public static String toIso(@NonNull Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC).toString();
    }

    /** Whole minutes from {@code from} to {@code to}, never negative (guards against clock skew). */
    public static long minutesBetween(@NonNull Instant from, @NonNull Instant to) {
        return Math.max(0, Duration.between(from, to).toMinutes());
    }

    /** "under 1 min", "12 min", "1 h 05 min", "2 d 3 h". */
    @NonNull
    public static String formatDuration(long minutes) {
        if (minutes < 1) {
            return "under 1 min";
        }
        if (minutes < 60) {
            return minutes + " min";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            return String.format(Locale.ENGLISH, "%d h %02d min", hours, minutes % 60);
        }
        return String.format(Locale.ENGLISH, "%d d %d h", hours / 24, hours % 24);
    }

    /** "just now", "12 min ago", "1 h 05 min ago", then an absolute time once older than 12 hours. */
    @NonNull
    public static String ago(@NonNull Instant then, @NonNull Instant now, @NonNull ZoneId zone) {
        long minutes = minutesBetween(then, now);
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 12 * 60) {
            return formatDuration(minutes) + " ago";
        }
        return dateTime(then, now, zone);
    }

    /** "14:32" today, "Yesterday 14:32", otherwise "12 Dec, 14:32". */
    @NonNull
    public static String dateTime(@NonNull Instant instant, @NonNull Instant now, @NonNull ZoneId zone) {
        ZonedDateTime local = instant.atZone(zone);
        LocalDate today = now.atZone(zone).toLocalDate();
        String clock = CLOCK.format(local);
        if (local.toLocalDate().equals(today)) {
            return clock;
        }
        if (local.toLocalDate().equals(today.minusDays(1))) {
            return "Yesterday " + clock;
        }
        return DAY_MONTH.format(local) + ", " + clock;
    }
}
