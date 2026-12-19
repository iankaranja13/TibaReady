package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;

import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Adapts Retrofit calls to {@link ResultCallback}s with consistent error mapping. */
final class Calls {

    private Calls() {
    }

    /** Delivers the response body, or the mapped error. */
    static <T> void enqueue(@NonNull Call<T> call, @NonNull ResultCallback<T> callback) {
        call.enqueue(new Callback<T>() {
            @Override
            public void onResponse(@NonNull Call<T> c, @NonNull Response<T> response) {
                if (response.isSuccessful()) {
                    callback.onResult(Result.success(response.body()));
                } else {
                    callback.onResult(Result.failure(ErrorMapper.fromResponse(response)));
                }
            }

            @Override
            public void onFailure(@NonNull Call<T> c, @NonNull Throwable t) {
                callback.onResult(Result.failure(ErrorMapper.fromThrowable(t)));
            }
        });
    }
}
