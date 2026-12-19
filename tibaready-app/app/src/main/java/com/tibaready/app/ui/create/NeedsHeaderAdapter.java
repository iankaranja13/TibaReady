package com.tibaready.app.ui.create;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.databinding.ViewNeedsHeaderBinding;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.StateView;

import java.util.ArrayList;
import java.util.List;

/**
 * The single header row above the facility list: what the patient needs (editable chips), a
 * one-line summary of how the facilities compare, and the loading or error state of the list.
 */
class NeedsHeaderAdapter extends RecyclerView.Adapter<NeedsHeaderAdapter.Holder> {

    interface Listener {
        void onNeedToggled(@NonNull Capability type, boolean required);

        void onAllowLimitedChanged(boolean allow);

        void onRetry();

        /** No facility can be chosen: send without one and escalate to the county. */
        void onEscalate();
    }

    /** What the list below the header is doing. */
    enum ListState { NO_NEEDS, LOADING, ERROR, EMPTY, READY }

    private static final Object UPDATE = new Object();

    private final Listener listener;
    private List<Capability> required = new ArrayList<>();
    private String hint = "";
    private String summary = "";
    private boolean showFacilityError;
    private boolean allowLimited = true;
    private boolean canEscalate;
    private ListState listState = ListState.LOADING;
    @Nullable private AppError error;

    NeedsHeaderAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    void update(@NonNull List<Capability> required, @NonNull String hint, @NonNull String summary,
                boolean showFacilityError, boolean allowLimited, boolean canEscalate,
                @NonNull ListState listState, @Nullable AppError error) {
        this.required = required;
        this.hint = hint;
        this.summary = summary;
        this.showFacilityError = showFacilityError;
        this.allowLimited = allowLimited;
        this.canEscalate = canEscalate;
        this.listState = listState;
        this.error = error;
        // A payload keeps the same row on screen, so a tapped chip does not flicker.
        notifyItemChanged(0, UPDATE);
    }

    @Override
    public int getItemCount() {
        return 1;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Holder holder = new Holder(ViewNeedsHeaderBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        for (Capability type : Capability.values()) {
            Chip chip = (Chip) inflater.inflate(R.layout.chip_filter, holder.binding.needs, false);
            chip.setId(View.generateViewId());
            chip.setText(Labels.capability(type));
            chip.setTag(type);
            chip.setOnClickListener(v -> listener.onNeedToggled(type, chip.isChecked()));
            holder.binding.needs.addView(chip);
        }
        holder.binding.allowLimited.setOnCheckedChangeListener((button, checked) -> {
            if (button.isPressed()) {
                listener.onAllowLimitedChanged(checked);
            }
        });
        holder.binding.escalate.setOnClickListener(v -> listener.onEscalate());
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ViewNeedsHeaderBinding b = holder.binding;
        for (int i = 0; i < b.needs.getChildCount(); i++) {
            Chip chip = (Chip) b.needs.getChildAt(i);
            chip.setChecked(required.contains((Capability) chip.getTag()));
        }
        if (b.allowLimited.isChecked() != allowLimited) {
            b.allowLimited.setChecked(allowLimited);
        }
        b.escalate.setVisibility(canEscalate && listState == ListState.EMPTY ? View.VISIBLE : View.GONE);
        b.needsHint.setText(hint);
        b.matchSummary.setText(summary);
        b.matchSummary.setVisibility(listState == ListState.READY ? View.VISIBLE : View.GONE);
        b.facilityError.setVisibility(showFacilityError ? View.VISIBLE : View.GONE);

        StateView state = holder.state;
        switch (listState) {
            case NO_NEEDS:
                state.showMessage(R.drawable.ic_tune,
                        b.getRoot().getContext().getString(R.string.facilities_no_needs_title),
                        b.getRoot().getContext().getString(R.string.facilities_no_needs_message), null);
                break;
            case LOADING:
                state.showLoading();
                break;
            case ERROR:
                state.showMessage(R.drawable.ic_cloud_off,
                        b.getRoot().getContext().getString(R.string.facilities_error_title),
                        error != null ? ErrorText.of(b.getRoot().getContext(), error) : null,
                        listener::onRetry);
                break;
            case EMPTY:
                state.showMessage(R.drawable.ic_local_hospital,
                        b.getRoot().getContext().getString(R.string.facilities_empty_title),
                        b.getRoot().getContext().getString(R.string.facilities_empty_message), null);
                break;
            default:
                state.hide();
                break;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ViewNeedsHeaderBinding binding;
        final StateView state;

        Holder(@NonNull ViewNeedsHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            this.state = new StateView(binding.state);
        }
    }
}
