package com.tibaready.app.ui.referrals;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.chip.Chip;
import com.google.android.material.snackbar.Snackbar;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.databinding.FragmentReferralListBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.domain.ReferralFilter;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.StateView;
import com.tibaready.app.ui.common.UiState;
import com.tibaready.app.ui.detail.ReferralDetailActivity;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The referral list: what this facility has been asked to take, and what it has sent. */
public class ReferralListFragment extends Fragment {

    /**
     * The backend has no push channel, so the list is re-read on this interval while it is on
     * screen. That is how a new request or an answer shows up, and what keeps "waiting 7 min" current.
     */
    private static final long REFRESH_INTERVAL_MS = 20_000;

    private FragmentReferralListBinding binding;
    private ReferralListViewModel viewModel;
    private ReferralAdapter adapter;
    private StateView stateView;
    @Nullable private String myFacilityId;
    private final Map<ReferralFilter, Chip> chips = new EnumMap<>(ReferralFilter.class);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable periodicRefresh = new Runnable() {
        @Override
        public void run() {
            viewModel.refresh(false);
            adapter.tick();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentReferralListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        // Activity-scoped so the list is still there when the user comes back from another tab.
        viewModel = new ViewModelProvider(requireActivity()).get(ReferralListViewModel.class);
        Profile profile = ServiceLocator.get().sessions.getProfile();
        myFacilityId = profile != null ? profile.facilityId : null;
        stateView = new StateView(binding.state);

        adapter = new ReferralAdapter(myFacilityId, referral ->
                startActivity(ReferralDetailActivity.newIntent(requireContext(), referral.id)));
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);

        binding.swipe.setOnRefreshListener(() -> viewModel.refresh(true));
        // The refresh layout's direct child is a frame, so tell it when the list can still scroll up.
        binding.swipe.setOnChildScrollUpCallback((parent, child) -> binding.list.canScrollVertically(-1));

        List<ReferralFilter> filters = ReferralFilter.forProfile(profile);
        chips.clear();
        binding.filters.removeAllViews();
        for (ReferralFilter filter : filters) {
            Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_filter, binding.filters, false);
            chip.setId(View.generateViewId());
            chip.setOnClickListener(v -> viewModel.setFilter(filter));
            binding.filters.addView(chip);
            chips.put(filter, chip);
        }
        if (viewModel.getFilter().getValue() == null || !filters.contains(viewModel.getFilter().getValue())) {
            viewModel.setFilter(filters.get(0));
        }

        viewModel.getFilter().observe(getViewLifecycleOwner(), filter -> render());
        viewModel.getState().observe(getViewLifecycleOwner(), state -> render());
        viewModel.getRefreshError().observe(getViewLifecycleOwner(), event -> {
            AppError error = event.consume();
            if (error != null) {
                Snackbar.make(binding.getRoot(), ErrorText.of(requireContext(), error), Snackbar.LENGTH_LONG)
                        .show();
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        handler.removeCallbacks(periodicRefresh);
        handler.post(periodicRefresh);
    }

    @Override
    public void onPause() {
        handler.removeCallbacks(periodicRefresh);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void render() {
        UiState<List<Referral>> state = viewModel.getState().getValue();
        ReferralFilter filter = viewModel.getFilter().getValue();
        if (binding == null || state == null || filter == null) {
            return;
        }
        Instant now = Instant.now();
        List<Referral> all = state.data != null ? state.data : Collections.emptyList();

        for (Map.Entry<ReferralFilter, Chip> entry : chips.entrySet()) {
            int count = entry.getKey().apply(all, myFacilityId, now).size();
            entry.getValue().setText(chipLabel(entry.getKey(), count, state.data != null));
            entry.getValue().setChecked(entry.getKey() == filter);
        }

        if (!state.loading) {
            binding.swipe.setRefreshing(false);
        }

        List<Referral> visible = filter.apply(all, myFacilityId, now);
        adapter.submitList(visible);

        if (state.data == null) {
            if (state.error != null) {
                stateView.showMessage(R.drawable.ic_cloud_off, getString(R.string.list_error_title),
                        ErrorText.of(requireContext(), state.error), () -> viewModel.refresh(true));
            } else {
                stateView.showLoading();
            }
        } else if (visible.isEmpty()) {
            stateView.showMessage(emptyIcon(filter), getString(emptyTitle(filter)),
                    getString(emptyMessage(filter)), null);
        } else {
            stateView.hide();
        }
    }

    @NonNull
    private String chipLabel(@NonNull ReferralFilter filter, int count, boolean loaded) {
        String label = getString(filterLabel(filter));
        // Counts matter on the tabs that mean "someone is waiting"; history is just history.
        boolean counted = filter == ReferralFilter.NEEDS_RESPONSE || filter == ReferralFilter.EXPECTED
                || filter == ReferralFilter.ACTIVE || filter == ReferralFilter.SENT;
        return loaded && counted ? getString(R.string.format_label_count, label, count) : label;
    }

    @StringRes
    private static int filterLabel(@NonNull ReferralFilter filter) {
        switch (filter) {
            case NEEDS_RESPONSE:
                return R.string.filter_needs_response;
            case EXPECTED:
                return R.string.filter_expected;
            case SENT:
                return R.string.filter_sent;
            case HISTORY:
                return R.string.filter_history;
            case ACTIVE:
                return R.string.filter_active;
            default:
                return R.string.filter_closed;
        }
    }

    private static int emptyIcon(@NonNull ReferralFilter filter) {
        return filter == ReferralFilter.NEEDS_RESPONSE ? R.drawable.ic_check_circle : R.drawable.ic_inbox;
    }

    @StringRes
    private static int emptyTitle(@NonNull ReferralFilter filter) {
        switch (filter) {
            case NEEDS_RESPONSE:
                return R.string.empty_needs_response_title;
            case EXPECTED:
                return R.string.empty_expected_title;
            case SENT:
            case ACTIVE:
                return R.string.empty_active_title;
            default:
                return R.string.empty_history_title;
        }
    }

    @StringRes
    private static int emptyMessage(@NonNull ReferralFilter filter) {
        switch (filter) {
            case NEEDS_RESPONSE:
                return R.string.empty_needs_response_message;
            case EXPECTED:
                return R.string.empty_expected_message;
            case SENT:
            case ACTIVE:
                return R.string.empty_active_message;
            default:
                return R.string.empty_history_message;
        }
    }
}
