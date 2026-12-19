package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import com.tibaready.app.data.model.Referral;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out what changed on the server between two reads of the referral list. The backend has
 * no push channel, so the app re-reads the list while it is open and this class turns the
 * difference into change events: a referral that is new to this device, or one whose status or
 * receiving facility moved.
 *
 * <p>The first list after sign-in only sets the baseline; nothing in it is news. Changes this
 * device made itself are recorded through {@link #recordLocal} so they are not reported back.
 */
public final class ReferralTracker {

    private final Map<String, String> known = new HashMap<>();
    private boolean primed;

    /** @return the changes made elsewhere since the last read, oldest list position first */
    @NonNull
    public synchronized List<ReferralChange> observe(@NonNull List<Referral> list) {
        List<ReferralChange> changes = new ArrayList<>();
        for (Referral referral : list) {
            if (referral == null || referral.id == null) {
                continue;
            }
            String fingerprint = fingerprint(referral);
            String previous = known.put(referral.id, fingerprint);
            if (!primed) {
                continue;
            }
            if (previous == null) {
                changes.add(new ReferralChange(ReferralChange.Type.CREATED, referral, false));
            } else if (!previous.equals(fingerprint)) {
                changes.add(new ReferralChange(ReferralChange.Type.UPDATED, referral, false));
            }
        }
        primed = true;
        return changes;
    }

    /** Notes a change this device made, so the next list read does not report it as news. */
    public synchronized void recordLocal(@NonNull Referral referral) {
        if (referral.id != null) {
            known.put(referral.id, fingerprint(referral));
        }
    }

    /** Forgets everything. Called when the user signs out. */
    public synchronized void reset() {
        known.clear();
        primed = false;
    }

    @NonNull
    private static String fingerprint(@NonNull Referral referral) {
        return referral.status + '|' + referral.receivingFacilityId;
    }
}
