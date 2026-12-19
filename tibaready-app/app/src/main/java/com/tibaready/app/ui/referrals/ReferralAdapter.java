package com.tibaready.app.ui.referrals;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.tibaready.app.R;
import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.databinding.ItemReferralBinding;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.StatusStyle;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/** Referral cards. What each card emphasises depends on which side of the referral the user is on. */
public class ReferralAdapter extends ListAdapter<Referral, ReferralAdapter.Holder> {

    public interface OnReferralClick {
        void onClick(@NonNull Referral referral);
    }

    /** Payload for a rebind that only needs to refresh elapsed-time text. */
    private static final Object TICK = new Object();

    @Nullable private final String myFacilityId;
    private final OnReferralClick onClick;

    /** @param myFacilityId the signed-in user's facility, which decides how each card reads */
    public ReferralAdapter(@Nullable String myFacilityId, @NonNull OnReferralClick onClick) {
        super(DIFF);
        this.myFacilityId = myFacilityId;
        this.onClick = onClick;
    }

    /** Re-renders "7 min ago" style text without reloading data. */
    public void tick() {
        notifyItemRangeChanged(0, getItemCount(), TICK);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemReferralBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Referral referral = getItem(position);
        ItemReferralBinding b = holder.binding;
        Context context = b.getRoot().getContext();
        Instant now = Instant.now();
        ZoneId zone = ZoneId.systemDefault();
        ReferralStatus status = referral.referralStatus();
        boolean incoming = myFacilityId != null && myFacilityId.equals(referral.receivingFacilityId);

        // The list endpoint carries no clinical data, so there is no urgency to show here.
        b.urgency.setVisibility(View.GONE);
        Instant submitted = TimeUtil.parse(referral.submittedAt);
        b.time.setText(submitted != null ? TimeUtil.ago(submitted, now, zone) : "");
        b.emergency.setText(Labels.emergency(referral.emergency()));
        b.patient.setText(context.getString(R.string.format_patient_reference,
                referral.patientReference != null ? referral.patientReference : "–"));

        if (incoming) {
            b.facility.setText(context.getString(R.string.list_from_facility,
                    orUnknown(context, referral.referringFacilityName)));
        } else if (referral.receivingFacilityId == null) {
            b.facility.setText(R.string.list_no_facility);
        } else if (referral.isAwaitingSeveral()) {
            b.facility.setText(context.getString(R.string.list_to_several, referral.askedFacilityNames.size()));
        } else {
            b.facility.setText(context.getString(R.string.list_to_facility,
                    orUnknown(context, referral.receivingFacilityName)));
        }

        b.status.setText(incoming && status == ReferralStatus.AWAITING_RESPONSE
                ? R.string.status_needs_response
                : Labels.status(status));
        StatusStyle.of(status).applyTo(b.status);
        b.statusDetail.setText(statusDetail(context, referral, status, now, zone));

        b.card.setOnClickListener(v -> onClick.onClick(referral));
    }

    @NonNull
    private static String statusDetail(@NonNull Context context, @NonNull Referral referral,
                                       @NonNull ReferralStatus status, @NonNull Instant now, @NonNull ZoneId zone) {
        if (status == ReferralStatus.AWAITING_RESPONSE) {
            // Time since the last change: for a re-routed referral, since it reached this facility.
            Instant since = TimeUtil.parse(referral.updatedAt != null ? referral.updatedAt : referral.submittedAt);
            return since == null ? "" : context.getString(R.string.list_waiting,
                    TimeUtil.formatDuration(Math.max(0, TimeUtil.minutesBetween(since, now))));
        }
        Instant updated = TimeUtil.parse(referral.updatedAt);
        return updated == null ? "" : TimeUtil.dateTime(updated, now, zone);
    }

    @NonNull
    private static String orUnknown(@NonNull Context context, @Nullable String name) {
        return name != null ? name : context.getString(R.string.facility_unknown);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemReferralBinding binding;

        Holder(@NonNull ItemReferralBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final DiffUtil.ItemCallback<Referral> DIFF = new DiffUtil.ItemCallback<Referral>() {
        @Override
        public boolean areItemsTheSame(@NonNull Referral a, @NonNull Referral b) {
            return Objects.equals(a.id, b.id);
        }

        @Override
        public boolean areContentsTheSame(@NonNull Referral a, @NonNull Referral b) {
            return Objects.equals(a.status, b.status)
                    && Objects.equals(a.updatedAt, b.updatedAt)
                    && Objects.equals(a.receivingFacilityId, b.receivingFacilityId);
        }
    };
}
