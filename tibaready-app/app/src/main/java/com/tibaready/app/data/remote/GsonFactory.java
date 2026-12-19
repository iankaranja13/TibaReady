package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializer;
import com.tibaready.app.data.model.StructuredNote;

/** The Gson configuration shared by every backend call: camelCase fields map to snake_case JSON. */
public final class GsonFactory {

    private GsonFactory() {
    }

    @NonNull
    public static Gson create() {
        return new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .registerTypeAdapter(StructuredNote.class, NOTE_READER)
                .registerTypeAdapter(StructuredNote.class, NOTE_WRITER)
                .create();
    }

    /**
     * {@code ai_structured_notes} is free-form JSON on the server. This app stores the three
     * sections the AI endpoint returns plus the missing-items list and the two-language summary.
     * Reading is tolerant: whatever another client stored there must never stop a referral from
     * opening, so anything that is not the expected shape is simply left out.
     */
    private static final JsonDeserializer<StructuredNote> NOTE_READER = (json, type, context) -> {
        if (json == null || !json.isJsonObject()) {
            return null;
        }
        JsonObject object = json.getAsJsonObject();
        StructuredNote note = new StructuredNote();
        note.situation = text(object.get("situation"));
        note.background = text(object.get("background"));
        note.observations = text(object.get("observations"));
        JsonElement missing = object.get("missing_fields");
        if (missing != null && missing.isJsonArray()) {
            for (JsonElement element : missing.getAsJsonArray()) {
                String item = text(element);
                if (item != null) {
                    note.missingFields.add(item);
                }
            }
        }
        JsonElement summary = object.get("bilingual_summary");
        if (summary != null && summary.isJsonObject()) {
            note.summaryEn = text(summary.getAsJsonObject().get("en"));
            note.summarySw = text(summary.getAsJsonObject().get("sw"));
        }
        note.generatedBy = text(object.get("generated_by"));
        return note.isEmpty() ? null : note;
    };

    private static final JsonSerializer<StructuredNote> NOTE_WRITER = (note, type, context) -> {
        JsonObject object = new JsonObject();
        object.addProperty("situation", orEmpty(note.situation));
        object.addProperty("background", orEmpty(note.background));
        object.addProperty("observations", orEmpty(note.observations));
        JsonArray missing = new JsonArray();
        if (note.missingFields != null) {
            for (String item : note.missingFields) {
                missing.add(item);
            }
        }
        object.add("missing_fields", missing);
        JsonObject summary = new JsonObject();
        summary.addProperty("en", orEmpty(note.summaryEn));
        summary.addProperty("sw", orEmpty(note.summarySw));
        object.add("bilingual_summary", summary);
        return object;
    };

    @Nullable
    private static String text(@Nullable JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        String value = element.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    @NonNull
    private static String orEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }
}
