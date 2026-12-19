package com.tibaready.app.notify;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.core.content.ContextCompat;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralSide;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.data.session.SessionManager;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.detail.ReferralDetailActivity;

/**
 * Raises a notification when another facility does something this user is waiting on: a new
 * request arrives, a request is accepted or declined, a patient sets off or arrives.
 *
 * <p>The backend has no push channel. Changes are found by re-reading the referral list while the
 * app is open (see {@link com.tibaready.app.data.repo.ReferralTracker}), so alerts appear while a
 * referral screen is on display and not when the app is closed. Reaching a closed app needs
 * server-sent push, which is a backend and deployment step described in the README.
 *
 * <p>Notification text carries the emergency category and the referral reference only: never the
 * patient reference and never clinical detail.
 */
public final class ReferralAlerts implements DataChangeBus.Listener {

    private static final String CHANNEL_ID = "referral_alerts";

    private final Context app;
    private final SessionManager sessions;

    public ReferralAlerts(@NonNull Context app, @NonNull SessionManager sessions) {
        this.app = app;
        this.sessions = sessions;
    }

    public static void createChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    context.getString(R.string.alerts_channel_name), NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription(context.getString(R.string.alerts_channel_description));
            channel.enableVibration(true);
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onReferralChanged(@NonNull ReferralChange change) {
        Referral referral = change.referral;
        if (change.local || referral.id == null) {
            return;
        }
        Profile me = sessions.getProfile();
        String emergency = app.getString(Labels.emergency(referral.emergency()));
        if (me != null && referral.acceptedElsewhere) {
            // Demo only: this facility was one of several asked, and another accepted first.
            post(referral, app.getString(R.string.alert_released_title), emergency);
            return;
        }
        ReferralSide side = me != null ? me.sideOf(referral) : null;
        if (side == null) {
            return;
        }
        int title = titleFor(side, referral.referralStatus());
        if (title == 0) {
            return;
        }
        boolean acceptedByNamed = side == ReferralSide.REFERRING
                && referral.referralStatus() == ReferralStatus.ACCEPTED && referral.receivingFacilityName != null;
        post(referral, acceptedByNamed
                ? app.getString(R.string.alert_accepted_by_title, referral.receivingFacilityName)
                : app.getString(title), emergency);
    }

    /** The headline for a change seen from one side, or 0 if that side does not need telling. */
    static int titleFor(@NonNull ReferralSide side, @NonNull ReferralStatus status) {
        if (side == ReferralSide.RECEIVING) {
            switch (status) {
                case AWAITING_RESPONSE:
                    return R.string.alert_new_request_title;
                case TRANSFERRED:
                case IN_TRANSIT:
                    return R.string.alert_in_transit_title;
                default:
                    return 0;
            }
        }
        switch (status) {
            case ACCEPTED:
                return R.string.alert_accepted_title;
            case DECLINED:
                return R.string.alert_declined_title;
            case ESCALATED:
                return R.string.alert_escalated_title;
            case ARRIVED:
                return R.string.alert_arrived_title;
            default:
                return 0;
        }
    }

    private void post(@NonNull Referral referral, @NonNull String title, @NonNull String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent intent = ReferralDetailActivity.newIntent(app, referral.id);
        PendingIntent open = TaskStackBuilder.create(app)
                .addNextIntentWithParentStack(intent)
                .getPendingIntent(referral.id.hashCode(),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        // What may appear on a locked screen: that something happened, with no clinical detail.
        NotificationCompat.Builder lockScreenVersion = new NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_tibaready)
                .setContentTitle(app.getString(R.string.app_name))
                .setContentText(app.getString(R.string.alert_lock_screen_text));

        String detail = referral.reference != null
                ? app.getString(R.string.alert_text_with_reference, text, referral.reference)
                : text;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_tibaready)
                .setColor(ContextCompat.getColor(app, R.color.brand_teal))
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(lockScreenVersion.build())
                .setAutoCancel(true)
                .setContentIntent(open);
        try {
            NotificationManagerCompat.from(app).notify(referral.id.hashCode(), builder.build());
        } catch (SecurityException e) {
            // Permission was revoked between the check and the call.
        }
    }
}
