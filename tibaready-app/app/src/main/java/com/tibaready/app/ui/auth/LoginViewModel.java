package com.tibaready.app.ui.auth;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.tibaready.app.core.AppError;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.ui.common.Event;

public class LoginViewModel extends ViewModel {

    private final AuthRepository auth = ServiceLocator.get().auth;

    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event<AppError>> error = new MutableLiveData<>();
    private final MutableLiveData<Event<Profile>> signedIn = new MutableLiveData<>();

    public LiveData<Boolean> isBusy() {
        return busy;
    }

    public LiveData<Event<AppError>> getError() {
        return error;
    }

    public LiveData<Event<Profile>> getSignedIn() {
        return signedIn;
    }

    public void signIn(@NonNull String email, @NonNull String password) {
        if (Boolean.TRUE.equals(busy.getValue())) {
            return;
        }
        busy.setValue(true);
        auth.signIn(email, password, result -> {
            busy.setValue(false);
            if (result.isSuccess()) {
                signedIn.setValue(new Event<>(result.getData()));
            } else {
                error.setValue(new Event<>(result.getError()));
            }
        });
    }

    public void signInDemo(@NonNull AuthRepository.DemoUser user) {
        if (Boolean.TRUE.equals(busy.getValue())) {
            return;
        }
        busy.setValue(true);
        auth.signInDemo(user, result -> {
            busy.setValue(false);
            if (result.isSuccess()) {
                signedIn.setValue(new Event<>(result.getData()));
            } else {
                error.setValue(new Event<>(result.getError()));
            }
        });
    }
}
