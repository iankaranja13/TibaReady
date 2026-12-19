package com.tibaready.app.ui.facilities;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.core.TimeUtil;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessCell;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.databinding.FragmentReadinessBinding;
import com.tibaready.app.databinding.ItemReadinessRowBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.StateView;
import com.tibaready.app.ui.common.StatusStyle;
import com.tibaready.app.ui.common.UiState;

import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;

/**
 * Where a facility says what it can offer right now. Built for a quick update between patients:
 * one row per resource, three large choices each, one save button. Each row shows what other
 * facilities currently see, including when an old report has lapsed to "unknown".
 */
public class ReadinessFragment extends Fragment {

    private FragmentReadinessBinding binding;
    private ReadinessViewModel viewModel;
    private StateView stateView;
    private boolean canEdit;
    /** True while the screen is copying model values into the controls, to ignore their callbacks. */
    private boolean syncingControls;
    private final Map<ReadinessResource, ItemReadinessRowBinding> rows = new EnumMap<>(ReadinessResource.class);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentReadinessBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(ReadinessViewModel.class);
        stateView = new StateView(binding.state);
        Profile profile = ServiceLocator.get().sessions.getProfile();
        canEdit = profile != null && profile.canUpdateReadiness();

        rows.clear();
        binding.rows.removeAllViews();
        for (ReadinessResource resource : ReadinessResource.values()) {
            ItemReadinessRowBinding row = ItemReadinessRowBinding.inflate(getLayoutInflater(), binding.rows, false);
            row.label.setText(Labels.resource(resource));
            row.choices.setEnabled(canEdit);
            row.choiceAvailable.setEnabled(canEdit);
            row.choiceLimited.setEnabled(canEdit);
            row.choiceUnavailable.setEnabled(canEdit);
            row.choices.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
                if (syncingControls) {
                    return;
                }
                int now = group.getCheckedButtonId();
                viewModel.select(resource, statusFor(now));
            });
            binding.rows.addView(row.getRoot());
            rows.put(resource, row);
        }

        binding.save.setVisibility(canEdit ? View.VISIBLE : View.GONE);
        binding.save.setOnClickListener(v -> viewModel.save());

        viewModel.getSaved().observe(getViewLifecycleOwner(), this::renderSaved);
        viewModel.getEditVersion().observe(getViewLifecycleOwner(), version -> renderSelection());
        viewModel.isSaving().observe(getViewLifecycleOwner(), saving -> renderSelection());
        viewModel.getSaveError().observe(getViewLifecycleOwner(), event -> {
            AppError error = event.consume();
            if (error != null) {
                Snackbar.make(binding.getRoot(), ErrorText.of(requireContext(), error), Snackbar.LENGTH_LONG).show();
            }
        });
        viewModel.getSavedEvent().observe(getViewLifecycleOwner(), event -> {
            if (event.consume() != null) {
                Snackbar.make(binding.getRoot(), R.string.readiness_saved, Snackbar.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        // Re-read on every visit: a report that was fresh an hour ago may have lapsed since.
        viewModel.load();
    }

    @Nullable
    private static ReadinessStatus statusFor(int buttonId) {
        if (buttonId == R.id.choice_available) {
            return ReadinessStatus.AVAILABLE;
        }
        if (buttonId == R.id.choice_limited) {
            return ReadinessStatus.LIMITED;
        }
        if (buttonId == R.id.choice_unavailable) {
            return ReadinessStatus.UNAVAILABLE;
        }
        return null;
    }

    private static int buttonFor(@Nullable ReadinessStatus status) {
        if (status == ReadinessStatus.AVAILABLE) {
            return R.id.choice_available;
        }
        if (status == ReadinessStatus.LIMITED) {
            return R.id.choice_limited;
        }
        if (status == ReadinessStatus.UNAVAILABLE) {
            return R.id.choice_unavailable;
        }
        return View.NO_ID;
    }

    /** What other facilities see for each resource right now. */
    private void renderSaved(@NonNull UiState<Facility> state) {
        Facility facility = state.data;
        if (facility == null) {
            binding.scroll.setVisibility(View.INVISIBLE);
            if (state.error != null) {
                stateView.showMessage(R.drawable.ic_cloud_off, getString(R.string.readiness_error_title),
                        ErrorText.of(requireContext(), state.error), () -> viewModel.load());
            } else {
                stateView.showLoading();
            }
            return;
        }
        stateView.hide();
        binding.scroll.setVisibility(View.VISIBLE);

        Instant now = Instant.now();
        int quiet = MaterialColors.getColor(binding.rows, com.google.android.material.R.attr.colorOnSurfaceVariant);
        int caution = ContextCompat.getColor(requireContext(), R.color.caution);
        int needAttention = 0;
        for (Map.Entry<ReadinessResource, ItemReadinessRowBinding> entry : rows.entrySet()) {
            ItemReadinessRowBinding row = entry.getValue();
            ReadinessCell cell = facility.cell(entry.getKey());
            ReadinessStatus effective = cell != null ? cell.effective() : ReadinessStatus.UNKNOWN;
            row.current.setText(Labels.readiness(effective));
            StatusStyle.of(effective).applyTo(row.current);

            Instant reported = cell != null ? TimeUtil.parse(cell.lastUpdated) : null;
            if (reported == null) {
                row.reported.setText(R.string.readiness_never_reported);
                row.reported.setTextColor(quiet);
            } else {
                String ago = TimeUtil.ago(reported, now, ZoneId.systemDefault());
                String who = cell.updatedBy != null && !cell.updatedBy.isEmpty()
                        ? getString(R.string.readiness_reported_by, ago, cell.updatedBy)
                        : getString(R.string.readiness_reported, ago);
                if (cell.isStale) {
                    needAttention++;
                    row.reported.setText(getString(R.string.readiness_reported_stale, who));
                    row.reported.setTextColor(caution);
                } else {
                    row.reported.setText(who);
                    row.reported.setTextColor(quiet);
                }
            }
        }

        if (!facility.isActive()) {
            showWarning(getString(R.string.readiness_facility_inactive));
        } else if (!canEdit) {
            showWarning(getString(R.string.readiness_read_only));
        } else if (needAttention > 0) {
            showWarning(getResources().getQuantityString(R.plurals.readiness_stale_warning,
                    needAttention, needAttention));
        } else {
            binding.warning.setVisibility(View.GONE);
        }
    }

    private void showWarning(@NonNull String text) {
        binding.warning.setText(text);
        binding.warning.setVisibility(View.VISIBLE);
    }

    private void renderSelection() {
        if (binding == null) {
            return;
        }
        syncingControls = true;
        for (Map.Entry<ReadinessResource, ItemReadinessRowBinding> entry : rows.entrySet()) {
            int wanted = buttonFor(viewModel.selected(entry.getKey()));
            if (entry.getValue().choices.getCheckedButtonId() != wanted) {
                if (wanted == View.NO_ID) {
                    entry.getValue().choices.clearChecked();
                } else {
                    entry.getValue().choices.check(wanted);
                }
            }
        }
        syncingControls = false;

        boolean saving = Boolean.TRUE.equals(viewModel.isSaving().getValue());
        boolean dirty = viewModel.isDirty();
        binding.save.setEnabled(!saving && viewModel.hasSelection());
        binding.save.setText(dirty ? R.string.readiness_save : R.string.readiness_confirm);
        binding.saveMessage.setVisibility(canEdit ? View.VISIBLE : View.GONE);
        binding.saveMessage.setText(dirty ? R.string.readiness_unsaved : R.string.readiness_save_hint);
        binding.saveMessage.setTextColor(dirty
                ? ContextCompat.getColor(requireContext(), R.color.caution)
                : MaterialColors.getColor(binding.saveMessage,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
    }

    @Override
    public void onDestroyView() {
        rows.clear();
        binding = null;
        super.onDestroyView();
    }
}
