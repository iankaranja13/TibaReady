package com.tibaready.app.ui.common;

import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.databinding.ViewStateBinding;

/** Controls the shared loading / empty / error block (view_state.xml). */
public final class StateView {

    private final ViewStateBinding binding;

    public StateView(@NonNull ViewStateBinding binding) {
        this.binding = binding;
    }

    public void hide() {
        binding.getRoot().setVisibility(View.GONE);
    }

    public void showLoading() {
        binding.getRoot().setVisibility(View.VISIBLE);
        binding.stateProgress.setVisibility(View.VISIBLE);
        binding.stateIcon.setVisibility(View.GONE);
        binding.stateTitle.setVisibility(View.GONE);
        binding.stateMessage.setVisibility(View.GONE);
        binding.stateAction.setVisibility(View.GONE);
    }

    /**
     * @param retry shown as a "Try again" button when not null
     */
    public void showMessage(@DrawableRes int icon, @NonNull CharSequence title,
                            @Nullable CharSequence message, @Nullable Runnable retry) {
        binding.getRoot().setVisibility(View.VISIBLE);
        binding.stateProgress.setVisibility(View.GONE);
        binding.stateIcon.setVisibility(View.VISIBLE);
        binding.stateIcon.setImageResource(icon);
        binding.stateTitle.setVisibility(View.VISIBLE);
        binding.stateTitle.setText(title);
        binding.stateMessage.setVisibility(message == null ? View.GONE : View.VISIBLE);
        binding.stateMessage.setText(message);
        binding.stateAction.setVisibility(retry == null ? View.GONE : View.VISIBLE);
        binding.stateAction.setOnClickListener(retry == null ? null : v -> retry.run());
    }
}
