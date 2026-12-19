package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tibaready.app.core.AppError;

import java.io.IOException;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Response;

/**
 * Translates backend failures into {@link AppError}s.
 *
 * <p>The backend (Django REST Framework) reports a refused request in one of three shapes:
 * {@code {"detail": "..."}}, a map of field names to messages, or a bare list of messages for a
 * rule that is not about one field (such as "Referral is 'accepted', not awaiting a response.").
 * Those messages are written for users and are passed through for 400, 403, 409 and 503 only.
 * For everything else (expired sessions, missing records, server faults, gateway pages) only the
 * kind is kept, so internal details never reach a clinician.
 */
public final class ErrorMapper {

    private static final String CODE_AI_UNAVAILABLE = "ai_unavailable";
    private static final int MAX_DETAIL_LENGTH = 300;

    private ErrorMapper() {
    }

    @NonNull
    public static AppError fromThrowable(@Nullable Throwable t) {
        return AppError.of(t instanceof IOException ? AppError.Kind.NETWORK : AppError.Kind.UNKNOWN);
    }

    @NonNull
    public static AppError fromResponse(@NonNull Response<?> response) {
        String body = null;
        try (ResponseBody errorBody = response.errorBody()) {
            if (errorBody != null) {
                body = errorBody.string();
            }
        } catch (IOException ignored) {
            // Fall back to the status code alone.
        }
        return fromHttp(response.code(), body);
    }

    @NonNull
    public static AppError fromHttp(int status, @Nullable String body) {
        JsonElement json = parse(body);
        if (json != null && json.isJsonObject()
                && CODE_AI_UNAVAILABLE.equals(string(json.getAsJsonObject(), "code"))) {
            // The backend's own explanation here can name upstream status codes; the screen has
            // clearer wording of its own.
            return AppError.of(AppError.Kind.UNAVAILABLE);
        }
        if (status == 400 && json != null && json.isJsonArray()) {
            // A rule about the record as a whole. In practice: its state moved on underneath the
            // user (someone else answered, it was already transferred, and so on).
            return new AppError(AppError.Kind.CONFLICT, firstMessage(json));
        }
        AppError.Kind kind = kindForStatus(status);
        boolean passThrough = status == 400 || status == 403 || status == 409 || status == 503;
        return new AppError(kind, passThrough ? firstMessage(json) : null);
    }

    /** The first human-readable message in an error body, or null if there is none. */
    @Nullable
    private static String firstMessage(@Nullable JsonElement json) {
        String message = null;
        if (json == null) {
            return null;
        }
        if (json.isJsonPrimitive()) {
            message = json.getAsString();
        } else if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            for (JsonElement element : array) {
                message = firstMessage(element);
                if (message != null) {
                    break;
                }
            }
        } else if (json.isJsonObject()) {
            JsonObject object = json.getAsJsonObject();
            message = string(object, "detail");
            if (message == null) {
                for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                    if ("code".equals(entry.getKey())) {
                        continue;
                    }
                    message = firstMessage(entry.getValue());
                    if (message != null) {
                        break;
                    }
                }
            }
        }
        if (message == null) {
            return null;
        }
        message = message.trim();
        if (message.isEmpty() || message.length() > MAX_DETAIL_LENGTH || message.contains("<")) {
            return null;
        }
        return message;
    }

    @Nullable
    private static JsonElement parse(@Nullable String body) {
        if (body == null || body.isEmpty()) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(body);
            return element.isJsonObject() || element.isJsonArray() ? element : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static String string(@NonNull JsonObject json, @NonNull String name) {
        JsonElement element = json.get(name);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    @NonNull
    private static AppError.Kind kindForStatus(int status) {
        if (status == 401) {
            return AppError.Kind.UNAUTHORIZED;
        }
        if (status == 403) {
            return AppError.Kind.FORBIDDEN;
        }
        if (status == 404) {
            return AppError.Kind.NOT_FOUND;
        }
        if (status == 409) {
            return AppError.Kind.CONFLICT;
        }
        if (status == 429) {
            return AppError.Kind.RATE_LIMITED;
        }
        if (status == 400 || status == 422) {
            return AppError.Kind.VALIDATION;
        }
        if (status == 503) {
            return AppError.Kind.UNAVAILABLE;
        }
        if (status >= 500) {
            return AppError.Kind.SERVER;
        }
        return AppError.Kind.UNKNOWN;
    }
}
