package com.tibaready.app.ui.launch;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;

import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.auth.LoginActivity;
import com.tibaready.app.ui.main.MainActivity;

/** Entry point: shows the system splash, then routes to the home screen or to sign-in. */
public class LauncherActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        boolean signedIn = ServiceLocator.get().sessions.isSignedIn();
        startActivity(signedIn
                ? new Intent(this, MainActivity.class)
                : LoginActivity.newIntent(this, false));
        finish();
    }
}
