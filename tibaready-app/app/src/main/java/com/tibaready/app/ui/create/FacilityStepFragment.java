package com.tibaready.app.ui.create;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.snackbar.Snackbar;
import com.tibaready.app.R;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.databinding.FragmentStepFacilityBinding;
import com.tibaready.app.domain.DraftValidator;
import com.tibaready.app.ui.common.Labels;
import com.tibaready.app.ui.common.UiState;
import com.tibaready.app.ui.facilities.FacilityCard;
import com.tibaready.app.ui.facilities.FacilityCardAdapter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Step 3: choose the receiving facility. The server decides which facilities are eligible for
 * what this patient needs (verified capability and readiness reported recently); this screen
 * shows that answer and never widens it.
 */
public class FacilityStepFragment extends Fragment implements NeedsHeaderAdapter.Listener {

    private FragmentStepFacilityBinding binding;
    private NewReferralViewModel viewModel;
    private NeedsHeaderAdapter headerAdapter;
    private FacilityCardAdapter matchAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStepFacilityBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(requireActivity()).get(NewReferralViewModel.class);

        headerAdapter = new NeedsHeaderAdapter(this);
        matchAdapter = new FacilityCardAdapter(true, this::onFacilityTapped);
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(new ConcatAdapter(headerAdapter, matchAdapter));
        RecyclerView.ItemAnimator animator = binding.list.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }

        viewModel.getMatches().observe(getViewLifecycleOwner(), matches -> render());
                viewModel.getProblems().observe(getViewLifecycleOwner(), problems -> render());
        viewModel.getSelectedFacilityIds().observe(getViewLifecycleOwner(), ids -> matchAdapter.setSelectedIds(ids));
    }

    private void onFacilityTapped(@NonNull FacilityCard card) {
        if (card.id != null && !viewModel.toggleFacility(card.id, card.name)) {
            Snackbar.make(binding.getRoot(), getString(R.string.facility_limit, viewModel.maxFacilities()),
                    Snackbar.LENGTH_LONG).show();
        }
    }

    private void render() {
        if (binding == null) {
            return;
        }
        ReferralDraft draft = viewModel.getDraft();
        UiState<List<FacilityMatch>> state = viewModel.getMatches().getValue();
        List<FacilityMatch> matches = state != null && state.data != null
                ? state.data : Collections.emptyList();
        Map<DraftValidator.Field, DraftValidator.Problem> problems = viewModel.getProblems().getValue();
        List<Capability> needs = Capability.fromKeys(draft.requiredResources);

        NeedsHeaderAdapter.ListState listState;
        if (needs.isEmpty()) {
            listState = NeedsHeaderAdapter.ListState.NO_NEEDS;
        } else if (state == null || (state.data == null && state.error == null)) {
            listState = NeedsHeaderAdapter.ListState.LOADING;
        } else if (state.data == null) {
            listState = NeedsHeaderAdapter.ListState.ERROR;
        } else if (matches.isEmpty()) {
            listState = state.loading ? NeedsHeaderAdapter.ListState.LOADING : NeedsHeaderAdapter.ListState.EMPTY;
        } else {
            listState = NeedsHeaderAdapter.ListState.READY;
        }

        String hint;
        if (viewModel.isReroute()) {
            hint = getString(R.string.needs_hint_reroute);
        } else if (draft.resourcesEdited || draft.emergencyType == null) {
            hint = getString(R.string.needs_hint);
        } else {
            hint = getString(R.string.needs_hint_suggested,
                    getString(Labels.emergency(EmergencyType.fromKey(draft.emergencyType))));
        }
        String summary = getResources().getQuantityString(R.plurals.match_summary, matches.size(), matches.size());
        if (viewModel.maxFacilities() > 1) {
            summary = summary + " " + getString(R.string.match_summary_several, viewModel.maxFacilities());
        }
        headerAdapter.update(needs, hint, summary,
                problems != null && problems.containsKey(DraftValidator.Field.FACILITY),
                draft.allowLimited, !viewModel.isReroute(), listState, state != null ? state.error : null);

        Instant now = Instant.now();
        List<FacilityCard> cards = new ArrayList<>();
        for (FacilityMatch match : matches) {
            cards.add(FacilityCard.ofMatch(requireContext(), match, draft.requiredResources,
                    viewModel.phoneOf(match.facilityId), now));
        }
        matchAdapter.submit(cards);
    }

    @Override
    public void onNeedToggled(@NonNull Capability capability, boolean needed) {
        viewModel.setNeed(capability, needed);
    }

    @Override
    public void onAllowLimitedChanged(boolean allow) {
        viewModel.setAllowLimited(allow);
    }

    @Override
    public void onEscalate() {
        viewModel.chooseEscalation();
    }

    @Override
    public void onRetry() {
        viewModel.loadMatches();
    }

    @Override
    public void onDestroyView() {
        binding.list.setAdapter(null);
        binding = null;
        super.onDestroyView();
    }
}
