package com.tibaready.app.ui.common;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.graphics.Typeface;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.Observations;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.ReadinessCell;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Small text-building helpers shared by several screens. */
public final class Formatters {

    private static final String SEPARATOR = " · ";

    private Formatters() {
    }

    /** "29 yrs · Antenatal, 35 weeks · G1 P0", leaving out whatever is unknown. */
    @NonNull
    public static String patientDetails(@NonNull Context context, @Nullable Integer age,
                                        @Nullable String pregnancyStatusKey, @Nullable Integer gestationWeeks,
                                        @Nullable Integer gravida, @Nullable Integer parity) {
        List<String> parts = new ArrayList<>();
        if (age != null) {
            parts.add(context.getString(R.string.format_age, age));
        }
        PregnancyStatus status = PregnancyStatus.fromKey(pregnancyStatusKey);
        if (status != null) {
            String label = context.getString(Labels.pregnancy(status));
            if (gestationWeeks != null && status != PregnancyStatus.POSTPARTUM) {
                label = context.getString(R.string.format_status_weeks, label, gestationWeeks);
            }
            parts.add(label);
        } else if (gestationWeeks != null) {
            parts.add(context.getString(R.string.format_weeks, gestationWeeks));
        }
        if (gravida != null && parity != null) {
            parts.add(context.getString(R.string.format_gravida_parity, gravida, parity));
        } else if (gravida != null) {
            parts.add(context.getString(R.string.format_gravida, gravida));
        }
        return join(parts);
    }

    @NonNull
    public static String patientDetails(@NonNull Context context, @NonNull Observations obs) {
        return patientDetails(context, obs.age(), obs.pregnancyStatus(), obs.gestationWeeks(),
                obs.gravida(), obs.parity());
    }

    /** "BP 88/52 · Pulse 128 · RR 26 · Temp 36.4 °C · SpO2 95%", or a "not recorded" line. */
    @NonNull
    public static String vitalsLine(@NonNull Context context, @Nullable Integer systolic,
                                    @Nullable Integer diastolic, @Nullable Integer pulse,
                                    @Nullable Integer respRate, @Nullable Double temperature,
                                    @Nullable Integer spo2) {
        List<String> parts = new ArrayList<>();
        if (systolic != null && diastolic != null) {
            parts.add(context.getString(R.string.format_bp, systolic, diastolic));
        }
        if (pulse != null) {
            parts.add(context.getString(R.string.format_pulse, pulse));
        }
        if (respRate != null) {
            parts.add(context.getString(R.string.format_resp_rate, respRate));
        }
        if (temperature != null) {
            parts.add(context.getString(R.string.format_temperature, temperature(temperature)));
        }
        if (spo2 != null) {
            parts.add(context.getString(R.string.format_spo2, spo2));
        }
        return parts.isEmpty() ? context.getString(R.string.vitals_none) : join(parts);
    }

    @NonNull
    public static String temperature(double value) {
        return String.format(Locale.ENGLISH, "%.1f", value);
    }

    /** "Level 5 · Kati sub-county", leaving out whatever is unknown. */
    @NonNull
    public static String facilityMeta(@NonNull Context context, int level, @Nullable String subCounty) {
        List<String> parts = new ArrayList<>();
        if (level > 0) {
            parts.add(context.getString(R.string.format_level, level));
        }
        if (subCounty != null && !subCounty.trim().isEmpty()) {
            parts.add(subCounty.trim());
        }
        return join(parts);
    }

    /** One bullet per line. */
    @NonNull
    public static String bullets(@Nullable List<String> items) {
        StringBuilder sb = new StringBuilder();
        if (items != null) {
            for (String item : items) {
                if (item == null || item.trim().isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append("•  ").append(item.trim());
            }
        }
        return sb.toString();
    }

    /** Comma-separated names of what the patient needs, or a "none specified" line. */
    @NonNull
    public static String capabilityNames(@NonNull Context context, @Nullable List<String> capabilityKeys) {
        List<String> names = new ArrayList<>();
        for (Capability capability : Capability.fromKeys(capabilityKeys)) {
            names.add(context.getString(Labels.capability(capability)));
        }
        return names.isEmpty()
                ? context.getString(R.string.resources_none)
                : android.text.TextUtils.join(", ", names);
    }

    /**
     * One line per resource: its name and its readiness in words ("Blood for transfusion: Limited"),
     * with the word coloured. The word, not the colour, carries the meaning.
     *
     * @param resources which resources to list, in order
     */
    @NonNull
    public static CharSequence readinessLines(@NonNull Context context,
                                              @NonNull List<ReadinessResource> resources,
                                              @Nullable Map<String, ReadinessCell> readiness) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (ReadinessResource resource : resources) {
            ReadinessCell cell = readiness != null ? readiness.get(resource.key) : null;
            ReadinessStatus status = cell != null ? cell.effective() : ReadinessStatus.UNKNOWN;
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(context.getString(Labels.resource(resource))).append(": ");
            int start = sb.length();
            sb.append(context.getString(Labels.readiness(status)));
            sb.setSpan(new ForegroundColorSpan(ContextCompat.getColor(context, readinessColor(status))),
                    start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (cell != null && cell.isStale) {
                sb.append(' ').append(context.getString(R.string.readiness_stale_suffix));
            }
        }
        return sb;
    }

    @ColorRes
    public static int readinessColor(@NonNull ReadinessStatus status) {
        switch (status) {
            case AVAILABLE:
                return R.color.available;
            case LIMITED:
                return R.color.limited;
            case UNAVAILABLE:
                return R.color.unavailable;
            default:
                return R.color.readiness_unknown;
        }
    }

    /** The readiness resources behind a set of needed capabilities, without duplicates. */
    @NonNull
    public static List<ReadinessResource> resourcesFor(@Nullable List<String> capabilityKeys) {
        List<ReadinessResource> resources = new ArrayList<>();
        for (Capability capability : Capability.fromKeys(capabilityKeys)) {
            if (capability.resource != null && !resources.contains(capability.resource)) {
                resources.add(capability.resource);
            }
        }
        return resources;
    }

    /** First letters of up to two name parts, skipping titles such as "Dr.". */
    @NonNull
    public static String initials(@Nullable String fullName) {
        if (fullName == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : fullName.trim().split("\\s+")) {
            if (part.isEmpty() || part.endsWith(".")) {
                continue;
            }
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (sb.length() == 2) {
                break;
            }
        }
        return sb.toString();
    }

    @NonNull
    public static String join(@NonNull List<String> parts) {
        return android.text.TextUtils.join(SEPARATOR, parts);
    }
}
