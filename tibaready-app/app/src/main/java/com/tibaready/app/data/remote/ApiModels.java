package com.tibaready.app.data.remote;

import androidx.annotation.Nullable;

import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.StructuredNote;

import java.util.List;
import java.util.Map;

/** Request and response bodies that exist only on the wire. Field names map to snake_case JSON. */
final class ApiModels {

    private ApiModels() {
    }

    static final class LoginBody {
        final String email;
        final String password;

        LoginBody(String email, String password) {
            this.email = email;
            this.password = password;
        }
    }

    static final class LoginResponse {
        String access;
        String refresh;
        User user;

        static final class User {
            String id;
            String email;
        }
    }

    static final class RefreshBody {
        final String refresh;

        RefreshBody(String refresh) {
            this.refresh = refresh;
        }
    }

    static final class RefreshResponse {
        String access;
        /** Present only if the server is configured to rotate refresh tokens. */
        @Nullable String refresh;
    }

    /** One page of a list endpoint. */
    static final class Page<T> {
        int count;
        @Nullable String next;
        List<T> results;
    }

    static final class ReferralBody {
        String patientReference;
        String referringFacility;
        @Nullable String receivingFacility;
        String emergencyCategory;
        String originalNotes;
        String interventionsDocumented;
        Map<String, Object> clinicalObservations;
        List<String> requiredResources;
        @Nullable StructuredNote aiStructuredNotes;
        boolean clinicianConfirmed;
    }

    static final class DecisionBody {
        final String decision;
        final String reason;
        @Nullable final String declineReason;

        DecisionBody(String decision, String reason, @Nullable String declineReason) {
            this.decision = decision;
            this.reason = reason;
            this.declineReason = declineReason;
        }
    }

    static final class StatusBody {
        final String status;
        final String notes;
        @Nullable final String escalationReason;

        StatusBody(String status, String notes, @Nullable String escalationReason) {
            this.status = status;
            this.notes = notes;
            this.escalationReason = escalationReason;
        }
    }

    static final class RerouteBody {
        final String receivingFacility;

        RerouteBody(String receivingFacility) {
            this.receivingFacility = receivingFacility;
        }
    }

    static final class ReadinessBody {
        final String resource;
        final String status;

        ReadinessBody(String resource, String status) {
            this.resource = resource;
            this.status = status;
        }
    }

    static final class MatchResponse {
        List<FacilityMatch> results;
    }

    static final class DraftAiBody {
        final String rawNotes;
        final String language;

        DraftAiBody(String rawNotes, String language) {
            this.rawNotes = rawNotes;
            this.language = language;
        }
    }

    static final class DraftAiResponse {
        Sections aiStructuredNotes;
        List<String> missingFields;
        Summary bilingualSummary;

        static final class Sections {
            String situation;
            String background;
            String observations;
        }

        static final class Summary {
            String en;
            String sw;
        }
    }
}
