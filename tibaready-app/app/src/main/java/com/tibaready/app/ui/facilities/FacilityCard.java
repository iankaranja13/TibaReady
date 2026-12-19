package com.tibaready.app.ui.facilities;

import android.content.Context;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.R;
import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.ReadinessCell;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.ui.common.Formatters;
import com.tibaready.app.ui.common.Labels;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Everything one facility card shows, worked out once so the adapter only has to bind it. */
public final class FacilityCard {

    public String id;
    public String name;
    public String meta;
    @Nullable public String phone;
    public String pill;
    @ColorRes public int pillContainer;
    @ColorRes public int pillContent;
    /** One line per resource with its readiness in words. Empty when nothing applies. */
    public CharSequence readiness = "";
    public String freshness = "";
    public boolean freshnessCaution;
    @Nullable public String note;

    private FacilityCard() {
    }

    /** A directory entry: the whole picture for one facility. */
    @NonNull
    public static FacilityCard ofFacility(@NonNull Context context, @NonNull Facility facility, @NonNull Instant now) {
        FacilityCard card = new FacilityCard();
        card.id = facility.id;
        card.name = facility.name;
        card.meta = Formatters.facilityMeta(context, facility.level, facility.subCounty);
        card.phone = facility.callNumber();
        if (facility.receivesMaternalEmergencies()) {
            card.pill = context.getString(R.string.fit_receives);
            card.pillContainer = R.color.status_accepted_container;
            card.pillContent = R.color.status_accepted_content;
        } else {
            card.pill = context.getString(R.string.fit_not_receiving);
            card.pillContainer = R.color.status_neutral_container;
            card.pillContent = R.color.status_neutral_content;
        }
        card.readiness = Formatters.readinessLines(context,
                Arrays.asList(ReadinessResource.values()), facility.readiness);
        fillFreshness(card, context, facility.readiness, now);

        List<String> verified = new ArrayList<>();
        for (Capability capability : Capability.fromKeys(facility.verifiedCapabilityKeys())) {
            verified.add(context.getString(Labels.capability(capability)));
        }
        card.note = verified.isEmpty()
                ? context.getString(R.string.facility_no_verified_capabilities)
                : context.getString(R.string.facility_verified_capabilities,
                android.text.TextUtils.join(", ", verified));
        return card;
    }

    /**
     * A facility the server found eligible for this patient.
     *
     * @param needs the capability keys asked for
     * @param phone the facility's number if the directory has been loaded, else null
     */
    @NonNull
    public static FacilityCard ofMatch(@NonNull Context context, @NonNull FacilityMatch match,
                                       @NonNull List<String> needs, @Nullable String phone, @NonNull Instant now) {
        FacilityCard card = new FacilityCard();
        card.id = match.facilityId;
        card.name = match.name;
        card.meta = Formatters.facilityMeta(context, match.level, match.subCounty);
        card.phone = phone;
        int limited = match.limitedCount();
        if (match.declined) {
            card.pill = context.getString(R.string.fit_declined);
            card.pillContainer = R.color.status_neutral_container;
            card.pillContent = R.color.status_neutral_content;
        } else if (limited > 0) {
            card.pill = context.getResources().getQuantityString(R.plurals.fit_limited, limited, limited);
            card.pillContainer = R.color.status_pending_container;
            card.pillContent = R.color.status_pending_content;
        } else {
            card.pill = context.getString(R.string.fit_ready);
            card.pillContainer = R.color.status_accepted_container;
            card.pillContent = R.color.status_accepted_content;
        }
        card.readiness = Formatters.readinessLines(context, Formatters.resourcesFor(needs), match.readiness);
        fillFreshness(card, context, match.readiness, now);
        return card;
    }

    /** States the age of the oldest report on the card: a card is only as current as its oldest line. */
    private static void fillFreshness(@NonNull FacilityCard card, @NonNull Context context,
                                      @Nullable Map<String, ReadinessCell> readiness, @NonNull Instant now) {
        Instant oldest = null;
        boolean anyStale = false;
        if (readiness != null) {
            for (ReadinessCell cell : readiness.values()) {
                if (cell == null) {
                    continue;
                }
                anyStale |= cell.isStale;
                Instant at = TimeUtil.parse(cell.lastUpdated);
                if (at != null && (oldest == null || at.isBefore(oldest))) {
                    oldest = at;
                }
            }
        }
        if (oldest == null) {
            card.freshness = context.getString(R.string.readiness_none_reported);
            card.freshnessCaution = true;
            return;
        }
        String age = TimeUtil.formatDuration(Math.max(0, TimeUtil.minutesBetween(oldest, now)));
        card.freshness = context.getString(anyStale
                ? R.string.readiness_oldest_stale : R.string.readiness_oldest, age);
        card.freshnessCaution = anyStale;
    }
}
