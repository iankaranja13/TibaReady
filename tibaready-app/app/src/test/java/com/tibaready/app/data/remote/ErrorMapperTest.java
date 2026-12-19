package com.tibaready.app.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.tibaready.app.core.AppError;

import org.junit.Test;

import java.io.IOException;

public class ErrorMapperTest {

    @Test
    public void aRuleAboutTheWholeRecordIsAConflictWithItsSentence() {
        AppError error = ErrorMapper.fromHttp(400, "[\"Referral is 'accepted', not awaiting a response.\"]");

        assertEquals(AppError.Kind.CONFLICT, error.getKind());
        assertEquals("Referral is 'accepted', not awaiting a response.", error.getDetail());
    }

    @Test
    public void fieldErrorsAreValidationWithTheFirstMessage() {
        AppError error = ErrorMapper.fromHttp(400,
                "{\"reason\":[\"A reason is required when declining.\"],\"decline_reason\":[\"Required.\"]}");

        assertEquals(AppError.Kind.VALIDATION, error.getKind());
        assertEquals("A reason is required when declining.", error.getDetail());
    }

    @Test
    public void permissionRefusalsKeepTheBackendsExplanation() {
        AppError error = ErrorMapper.fromHttp(403, "{\"detail\":\"Only the referring facility can do this.\"}");

        assertEquals(AppError.Kind.FORBIDDEN, error.getKind());
        assertEquals("Only the referring facility can do this.", error.getDetail());
    }

    @Test
    public void aiOutageIsUnavailableWithoutUpstreamDetail() {
        AppError error = ErrorMapper.fromHttp(503,
                "{\"code\":\"ai_unavailable\",\"detail\":\"Upstream returned 529 overloaded_error\"}");

        assertEquals(AppError.Kind.UNAVAILABLE, error.getKind());
        assertNull(error.getDetail());
    }

    @Test
    public void detailIsDroppedForSessionMissingAndServerErrors() {
        assertNull(ErrorMapper.fromHttp(401, "{\"detail\":\"Given token not valid for any token type\"}").getDetail());
        assertNull(ErrorMapper.fromHttp(404, "{\"detail\":\"No Referral matches the given query.\"}").getDetail());
        assertNull(ErrorMapper.fromHttp(500, "{\"detail\":\"relation core_referral does not exist\"}").getDetail());
    }

    @Test
    public void htmlErrorPagesAreNeverShown() {
        AppError error = ErrorMapper.fromHttp(503, "<html><body>Bad gateway</body></html>");

        assertEquals(AppError.Kind.UNAVAILABLE, error.getKind());
        assertNull(error.getDetail());
        assertNull(ErrorMapper.fromHttp(400, "{\"detail\":\"<b>oops</b>\"}").getDetail());
    }

    @Test
    public void statusCodesMapToKinds() {
        assertEquals(AppError.Kind.UNAUTHORIZED, ErrorMapper.fromHttp(401, null).getKind());
        assertEquals(AppError.Kind.FORBIDDEN, ErrorMapper.fromHttp(403, "").getKind());
        assertEquals(AppError.Kind.NOT_FOUND, ErrorMapper.fromHttp(404, "not json").getKind());
        assertEquals(AppError.Kind.CONFLICT, ErrorMapper.fromHttp(409, "{}").getKind());
        assertEquals(AppError.Kind.RATE_LIMITED, ErrorMapper.fromHttp(429, "{}").getKind());
        assertEquals(AppError.Kind.VALIDATION, ErrorMapper.fromHttp(422, "{}").getKind());
        assertEquals(AppError.Kind.SERVER, ErrorMapper.fromHttp(502, null).getKind());
        assertEquals(AppError.Kind.UNKNOWN, ErrorMapper.fromHttp(418, null).getKind());
    }

    @Test
    public void connectionFailuresAreNetworkErrors() {
        assertEquals(AppError.Kind.NETWORK, ErrorMapper.fromThrowable(new IOException("timeout")).getKind());
        assertEquals(AppError.Kind.UNKNOWN, ErrorMapper.fromThrowable(new IllegalStateException()).getKind());
    }
}
