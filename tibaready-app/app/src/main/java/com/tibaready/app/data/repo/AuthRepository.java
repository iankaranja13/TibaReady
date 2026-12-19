package com.tibaready.app.data.repo;

import androidx.annotation.NonNull;

import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.Profile;

/** Sign-in, sign-out and the signed-in staff profile. */
public interface AuthRepository {

    /** The sample staff members offered on the sign-in screen in demo mode. */
    enum DemoUser {
        /** A nurse at a health centre that sends referrals. */
        REFERRING_NURSE,
        /** An on-call obstetrician at a hospital that receives them. */
        RECEIVING_DOCTOR
    }

    void signIn(@NonNull String email, @NonNull String password, @NonNull ResultCallback<Profile> callback);

    /** Demo mode only: signs in as a sample staff member. */
    void signInDemo(@NonNull DemoUser user, @NonNull ResultCallback<Profile> callback);

    /** Re-reads the profile and the user's own facility from the backend and updates the session. */
    void refreshProfile(@NonNull ResultCallback<Profile> callback);

    /** Ends the session on this device. */
    void signOut(@NonNull ResultCallback<Void> callback);
}
