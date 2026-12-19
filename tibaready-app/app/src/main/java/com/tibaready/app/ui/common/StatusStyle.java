package com.tibaready.app.ui.common;

import android.content.res.ColorStateList;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.tibaready.app.R;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.model.Urgency;

/**
 * The colour pair and icon for a status or urgency. Status is always shown as text as well, so
 * colour reinforces the meaning without being the only way to read it.
 */
public final class StatusStyle {

    @ColorRes public final int container;
    @ColorRes public final int content;
    @DrawableRes public final int icon;

    private StatusStyle(@ColorRes int container, @ColorRes int content, @DrawableRes int icon) {
        this.container = container;
        this.content = content;
        this.icon = icon;
    }

    @NonNull
    public static StatusStyle of(@NonNull ReferralStatus status) {
        switch (status) {
            case AWAITING_RESPONSE:
                return new StatusStyle(R.color.status_pending_container, R.color.status_pending_content,
                        R.drawable.ic_hourglass);
            case ACCEPTED:
                return new StatusStyle(R.color.status_accepted_container, R.color.status_accepted_content,
                        R.drawable.ic_check_circle);
            case DECLINED:
                return new StatusStyle(R.color.status_declined_container, R.color.status_declined_content,
                        R.drawable.ic_cancel);
            case ESCALATED:
                return new StatusStyle(R.color.status_declined_container, R.color.status_declined_content,
                        R.drawable.ic_warning);
            case TRANSFERRED:
            case IN_TRANSIT:
                return new StatusStyle(R.color.status_transit_container, R.color.status_transit_content,
                        R.drawable.ic_local_shipping);
            case ARRIVED:
                return new StatusStyle(R.color.status_arrived_container, R.color.status_arrived_content,
                        R.drawable.ic_done_all);
            case COMPLETED:
                return new StatusStyle(R.color.status_neutral_container, R.color.status_neutral_content,
                        R.drawable.ic_done_all);
            case SUBMITTED:
            default:
                return new StatusStyle(R.color.status_neutral_container, R.color.status_neutral_content,
                        R.drawable.ic_info);
        }
    }

    /** Readiness is always shown with its word; the colour only reinforces it. */
    @NonNull
    public static StatusStyle of(@NonNull ReadinessStatus status) {
        switch (status) {
            case AVAILABLE:
                return new StatusStyle(R.color.status_accepted_container, R.color.status_accepted_content, 0);
            case LIMITED:
                return new StatusStyle(R.color.status_pending_container, R.color.status_pending_content, 0);
            case UNAVAILABLE:
                return new StatusStyle(R.color.status_declined_container, R.color.status_declined_content, 0);
            default:
                return new StatusStyle(R.color.status_neutral_container, R.color.status_neutral_content, 0);
        }
    }

    @NonNull
    public static StatusStyle of(@NonNull Urgency urgency) {
        switch (urgency) {
            case CRITICAL:
                return new StatusStyle(R.color.urgency_critical_container, R.color.urgency_critical_content, 0);
            case STABLE:
                return new StatusStyle(R.color.urgency_stable_container, R.color.urgency_stable_content, 0);
            default:
                return new StatusStyle(R.color.urgency_urgent_container, R.color.urgency_urgent_content, 0);
        }
    }

    /** Colours a pill-styled TextView. */
    public void applyTo(@NonNull TextView pill) {
        applyPill(pill, container, content);
    }

    public static void applyPill(@NonNull TextView pill, @ColorRes int container, @ColorRes int content) {
        ViewCompat.setBackgroundTintList(pill,
                ColorStateList.valueOf(ContextCompat.getColor(pill.getContext(), container)));
        pill.setTextColor(ContextCompat.getColor(pill.getContext(), content));
    }
}
