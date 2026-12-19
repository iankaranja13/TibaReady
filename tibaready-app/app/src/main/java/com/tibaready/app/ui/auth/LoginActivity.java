package com.tibaready.app.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.tibaready.app.R;
import com.tibaready.app.core.AppError;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.databinding.ActivityLoginBinding;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.EdgeInsets;
import com.tibaready.app.ui.common.ErrorText;
import com.tibaready.app.ui.main.MainActivity;

/**
 * Sign-in. Accounts are provisioned by the county administrator (there is no self-registration: a role at
 * a facility is not something a user should be able to grant themselves). In demo builds the form
 * is replaced by two sample accounts.
 */
public class LoginActivity extends AppCompatActivity {

    private static final String EXTRA_SESSION_EXPIRED = "session_expired";

    private ActivityLoginBinding binding;
    private LoginViewModel viewModel;

    @NonNull
    public static Intent newIntent(@NonNull Context context, boolean sessionExpired) {
        return new Intent(context, LoginActivity.class).putExtra(EXTRA_SESSION_EXPIRED, sessionExpired);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeInsets.apply(binding.root, null);
        viewModel = new ViewModelProvider(this).get(LoginViewModel.class);

        boolean demo = ServiceLocator.get().demoMode;
        binding.form.setVisibility(demo ? View.GONE : View.VISIBLE);
        binding.demoCard.setVisibility(demo ? View.VISIBLE : View.GONE);

        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_SESSION_EXPIRED, false)) {
            showError(getString(R.string.login_session_expired));
        }

        binding.signIn.setOnClickListener(v -> submit());
        binding.password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit();
                return true;
            }
            return false;
        });
        binding.forgotPassword.setOnClickListener(v -> showPasswordHelp());
        binding.demoReferring.setOnClickListener(v -> viewModel.signInDemo(AuthRepository.DemoUser.REFERRING_NURSE));
        binding.demoReceiving.setOnClickListener(v -> viewModel.signInDemo(AuthRepository.DemoUser.RECEIVING_DOCTOR));

        viewModel.isBusy().observe(this, busy -> {
            boolean working = Boolean.TRUE.equals(busy);
            binding.progress.setVisibility(working ? View.VISIBLE : View.INVISIBLE);
            binding.signIn.setEnabled(!working);
            binding.forgotPassword.setEnabled(!working);
            binding.demoReferring.setEnabled(!working);
            binding.demoReceiving.setEnabled(!working);
        });
        viewModel.getError().observe(this, event -> {
            AppError error = event.consume();
            if (error != null) {
                showError(error.getKind() == AppError.Kind.UNAUTHORIZED
                        ? getString(R.string.login_invalid_credentials)
                        : ErrorText.of(this, error));
            }
        });
        viewModel.getSignedIn().observe(this, event -> {
            if (event.consume() != null) {
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            }
        });
    }

    private void submit() {
        String email = textOf(binding.email.getText());
        String password = binding.password.getText() == null ? "" : binding.password.getText().toString();
        binding.emailLayout.setError(null);
        binding.passwordLayout.setError(null);
        binding.error.setVisibility(View.GONE);

        boolean valid = true;
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.emailLayout.setError(getString(R.string.login_email_invalid));
            valid = false;
        }
        if (password.isEmpty()) {
            binding.passwordLayout.setError(getString(R.string.login_password_required));
            valid = false;
        }
        if (valid) {
            viewModel.signIn(email, password);
        }
    }

    /** Passwords are managed by the county administrator; the app cannot reset one. */
    private void showPasswordHelp() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.login_reset_title)
                .setMessage(R.string.login_reset_help)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    private void showError(@NonNull String message) {
        if (ServiceLocator.get().demoMode) {
            Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show();
            return;
        }
        binding.error.setText(message);
        binding.error.setVisibility(View.VISIBLE);
    }

    @NonNull
    private static String textOf(@Nullable CharSequence text) {
        return text == null ? "" : text.toString().trim();
    }
}
