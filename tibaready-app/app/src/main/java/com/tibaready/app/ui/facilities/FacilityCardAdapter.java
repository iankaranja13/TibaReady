package com.tibaready.app.ui.facilities;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.tibaready.app.R;
import com.tibaready.app.databinding.ItemFacilityMatchBinding;
import com.tibaready.app.ui.common.PhoneDialer;
import com.tibaready.app.ui.common.StatusStyle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Facility cards showing what each facility reports it can offer right now and how recently it
 * said so. Used for choosing where to refer, and read-only in the facility directory.
 */
public class FacilityCardAdapter extends ListAdapter<FacilityCard, FacilityCardAdapter.Holder> {

    public interface OnFacilityClick {
        void onClick(@NonNull FacilityCard match);
    }

    private final boolean selectable;
    @Nullable private final OnFacilityClick onClick;
    @NonNull private Set<String> selectedIds = new HashSet<>();

    /**
     * @param selectable true when a card can be chosen as the receiving facility
     */
    public FacilityCardAdapter(boolean selectable, @Nullable OnFacilityClick onClick) {
        super(DIFF);
        this.selectable = selectable;
        this.onClick = onClick;
    }

    public void submit(@NonNull List<FacilityCard> cards) {
        submitList(new ArrayList<>(cards));
    }

    public void setSelectedIds(@Nullable Collection<String> ids) {
        Set<String> next = ids == null ? new HashSet<>() : new HashSet<>(ids);
        if (!selectedIds.equals(next)) {
            selectedIds = next;
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemFacilityMatchBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        FacilityCard card = getItem(position);
        ItemFacilityMatchBinding b = holder.binding;
        Context context = b.getRoot().getContext();

        b.name.setText(card.name);
        b.meta.setText(card.meta);
        b.fit.setText(card.pill);
        StatusStyle.applyPill(b.fit, card.pillContainer, card.pillContent);

        boolean hasReadiness = card.readiness.length() > 0;
        b.resources.setVisibility(hasReadiness ? View.VISIBLE : View.GONE);
        b.resources.setText(card.readiness);

        b.freshness.setText(card.freshness);
        b.freshness.setTextColor(card.freshnessCaution
                ? ContextCompat.getColor(context, R.color.caution)
                : MaterialColors.getColor(b.freshness, com.google.android.material.R.attr.colorOnSurfaceVariant));

        boolean hasNote = card.note != null && !card.note.trim().isEmpty();
        b.note.setVisibility(hasNote ? View.VISIBLE : View.GONE);
        b.note.setText(hasNote ? card.note.trim() : null);

        b.call.setVisibility(PhoneDialer.hasNumber(card.phone) ? View.VISIBLE : View.INVISIBLE);
        b.call.setContentDescription(context.getString(R.string.action_call_named, card.name));
        b.call.setOnClickListener(v -> PhoneDialer.dial(context, card.phone));

        b.card.setCheckable(selectable);
        b.card.setChecked(selectable && card.id != null && selectedIds.contains(card.id));
        b.card.setClickable(selectable);
        b.card.setFocusable(selectable);
        b.card.setOnClickListener(selectable && onClick != null ? v -> onClick.onClick(card) : null);
        if (!selectable) {
            b.card.setClickable(false);
        }
    }

    public static final class Holder extends RecyclerView.ViewHolder {
        final ItemFacilityMatchBinding binding;

        Holder(@NonNull ItemFacilityMatchBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final DiffUtil.ItemCallback<FacilityCard> DIFF = new DiffUtil.ItemCallback<FacilityCard>() {
        @Override
        public boolean areItemsTheSame(@NonNull FacilityCard a, @NonNull FacilityCard b) {
            return Objects.equals(a.id, b.id);
        }

        @Override
        public boolean areContentsTheSame(@NonNull FacilityCard a, @NonNull FacilityCard b) {
            // Cards are rebuilt on every load and are cheap to rebind.
            return false;
        }
    };
}
