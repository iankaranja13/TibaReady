package com.tibaready.app.ui.facilities;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.databinding.FragmentFacilityDirectoryBinding;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.common.Inputs;
import com.tibaready.app.ui.common.StateView;
import com.tibaready.app.ui.common.UiState;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * A standing view of the county's receiving facilities and what each reports right now, for
 * planning ahead or finding a phone number without starting a referral.
 */
public class FacilityDirectoryFragment extends Fragment {

    private FragmentFacilityDirectoryBinding binding;
    private FacilityDirectoryViewModel viewModel;
    private FacilityCardAdapter adapter;
    private StateView stateView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentFacilityDirectoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(FacilityDirectoryViewModel.class);
        stateView = new StateView(binding.state);

        adapter = new FacilityCardAdapter(false, null);
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        RecyclerView.ItemAnimator animator = binding.list.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }

        binding.swipe.setOnRefreshListener(() -> viewModel.refresh());
        binding.swipe.setOnChildScrollUpCallback((parent, child) -> binding.list.canScrollVertically(-1));

        binding.search.setText(viewModel.getQuery().getValue());
        Inputs.onChange(binding.search, text -> viewModel.setQuery(text));

        viewModel.getState().observe(getViewLifecycleOwner(), state -> render());
        viewModel.getQuery().observe(getViewLifecycleOwner(), query -> render());
    }

    @Override
    public void onResume() {
        super.onResume();
        viewModel.refresh();
    }

    private void render() {
        UiState<List<Facility>> state = viewModel.getState().getValue();
        if (binding == null || state == null) {
            return;
        }
        if (!state.loading) {
            binding.swipe.setRefreshing(false);
        }
        if (state.data == null) {
            adapter.submit(Collections.emptyList());
            if (state.error != null) {
                stateView.showMessage(R.drawable.ic_cloud_off, getString(R.string.facilities_error_title),
                        ErrorText.of(requireContext(), state.error), () -> viewModel.refresh());
            } else {
                stateView.showLoading();
            }
            return;
        }

        String query = viewModel.getQuery().getValue();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        List<Facility> all = state.data;
        List<FacilityCard> visible = new ArrayList<>();
        for (Facility facility : all) {
            if (needle.isEmpty() || contains(facility.name, needle)
                    || contains(facility.subCounty, needle) || contains(facility.ward, needle)) {
                visible.add(FacilityCard.ofFacility(requireContext(), facility, now));
            }
        }
        adapter.submit(visible);
        if (all.isEmpty()) {
            stateView.showMessage(R.drawable.ic_local_hospital, getString(R.string.facilities_empty_title),
                    getString(R.string.facilities_empty_message), null);
        } else if (visible.isEmpty()) {
            stateView.showMessage(R.drawable.ic_search, getString(R.string.directory_no_results_title),
                    getString(R.string.directory_no_results_message), null);
        } else {
            stateView.hide();
        }
    }

    private static boolean contains(@Nullable String value, @NonNull String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    @Override
    public void onDestroyView() {
        binding.list.setAdapter(null);
        binding = null;
        super.onDestroyView();
    }
}
