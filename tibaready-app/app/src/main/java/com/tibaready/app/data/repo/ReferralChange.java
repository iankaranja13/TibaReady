package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import com.tibaready.app.data.model.Referral;

/** A referral was created or changed, either by this device or by someone at another facility. */
public final class ReferralChange {

    public enum Type { CREATED, UPDATED }

    @NonNull public final Type type;
    /** The referral as it now stands. Only the summary fields are guaranteed. */
    @NonNull public final Referral referral;
    /** True when this device made the change, so the user does not need to be alerted to it. */
    public final boolean local;

    public ReferralChange(@NonNull Type type, @NonNull Referral referral, boolean local) {
        this.type = type;
        this.referral = referral;
        this.local = local;
    }
}
