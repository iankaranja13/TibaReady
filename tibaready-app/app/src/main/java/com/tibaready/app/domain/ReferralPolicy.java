package com.tibaready.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralSide;
import com.tibaready.app.data.model.ReferralStatus;

import java.util.EnumSet;
import java.util.Set;

/**
 * Who may do what to a referral in each state. Used only to decide which buttons to show.
 * The backend enforces the same rules and remains the source of truth, so a stale screen can
 * never push a referral into an invalid state.
 */
public final class ReferralPolicy {

    public enum Action {
        ACCEPT,
        DECLINE,
        /** Referring side: the patient has been handed over for transfer. */
        MARK_TRANSFERRED,
        /** Referring side: the patient is on the road. */
        MARK_IN_TRANSIT,
        /** Receiving side: the patient has reached us. */
        MARK_ARRIVED,
        /** Receiving side: care has been taken over; close the referral. */
        COMPLETE,
        /** Referring side: ask the county referral coordinator to step in. */
        ESCALATE,
        /** Referring side: send a declined or escalated referral to another facility. */
        REROUTE
    }

    private ReferralPolicy() {
    }

    @NonNull
    public static Set<Action> allowedActions(@Nullable Profile profile, @Nullable Referral referral) {
        Set<Action> actions = EnumSet.noneOf(Action.class);
        if (profile == null || referral == null) {
            return actions;
        }
        ReferralSide side = profile.sideOf(referral);
        ReferralStatus status = referral.referralStatus();
        if (side == ReferralSide.RECEIVING) {
            switch (status) {
                case AWAITING_RESPONSE:
                    // Nurses and clinical officers can read an incoming request but not answer it.
                    if (profile.canDecide()) {
                        actions.add(Action.ACCEPT);
                        actions.add(Action.DECLINE);
                    }
                    break;
                case TRANSFERRED:
                case IN_TRANSIT:
                    actions.add(Action.MARK_ARRIVED);
                    break;
                case ARRIVED:
                    actions.add(Action.COMPLETE);
                    break;
                default:
                    break;
            }
        } else if (side == ReferralSide.REFERRING) {
            switch (status) {
                case SUBMITTED:
                case AWAITING_RESPONSE:
                    actions.add(Action.ESCALATE);
                    break;
                case ACCEPTED:
                    actions.add(Action.MARK_TRANSFERRED);
                    break;
                case TRANSFERRED:
                    actions.add(Action.MARK_IN_TRANSIT);
                    break;
                case DECLINED:
                    actions.add(Action.REROUTE);
                    actions.add(Action.ESCALATE);
                    break;
                case ESCALATED:
                    actions.add(Action.REROUTE);
                    break;
                default:
                    break;
            }
        }
        return actions;
    }

    public static boolean can(@Nullable Profile profile, @Nullable Referral referral, @NonNull Action action) {
        return allowedActions(profile, referral).contains(action);
    }
}
