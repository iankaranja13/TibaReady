package com.tibaready.app.ui.common;

import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.tibaready.app.BuildConfig;
import com.tibaready.app.data.session.SessionManager;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.auth.LoginActivity;

/**
 * Base for every screen that shows patient data. Requires a signed-in user, returns to the login
 * screen the moment the session ends, and in release builds keeps the screen out of screenshots
 * and the recent-apps preview.
 */
public abstract class BaseActivity extends AppCompatActivity {

    private final SessionManager.Listener sessionListener = new SessionManager.Listener() {
        @Override
        public void onSignedOut(boolean expired) {
            goToLogin(expired);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        if (!BuildConfig.DEBUG) {
            getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    /**
     * Call first in {@code onCreate}. Returns false (after redirecting to login) when there is no
     * session, which happens if the process was restarted after the session was cleared.
     */
    protected boolean ensureSignedIn() {
        if (ServiceLocator.get().sessions.isSignedIn()) {
            return true;
        }
        goToLogin(false);
        return false;
    }

    @Override
    protected void onStart() {
        super.onStart();
        ServiceLocator.get().sessions.addListener(sessionListener);
        if (!ServiceLocator.get().sessions.isSignedIn() && !isFinishing()) {
            goToLogin(false);
        }
    }

    @Override
    protected void onStop() {
        ServiceLocator.get().sessions.removeListener(sessionListener);
        super.onStop();
    }

    private void goToLogin(boolean expired) {
        Intent intent = LoginActivity.newIntent(this, expired);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
