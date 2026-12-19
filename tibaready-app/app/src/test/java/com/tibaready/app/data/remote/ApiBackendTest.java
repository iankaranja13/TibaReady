package com.tibaready.app.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.model.StructuredNote;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.data.repo.ReferralChange;
import com.tibaready.app.data.repo.ReferralTracker;
import com.tibaready.app.data.session.Session;
import com.tibaready.app.data.session.SessionManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/** The API client against a scripted server speaking the backend's JSON. */
public class ApiBackendTest {

    private static final String FACILITY_ID = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER_FACILITY_ID = "22222222-2222-2222-2222-222222222222";
    private static final String REFERRAL_ID = "33333333-3333-3333-3333-333333333333";

    private static final String ME = "{\"id\":\"u1\",\"email\":\"nurse@example.invalid\",\"full_name\":\"Sample Nurse\","
            + "\"role\":\"nurse\",\"county_name\":\"Demo County\",\"facility\":\"" + FACILITY_ID + "\","
            + "\"facility_name\":\"Sample Health Centre\",\"status\":\"active\","
            + "\"permissions\":{\"is_county_user\":false,\"can_update_readiness\":true,\"can_view_clinical_data\":true}}";
    private static final String FACILITY = "{\"id\":\"" + FACILITY_ID + "\",\"name\":\"Sample Health Centre\","
            + "\"level\":3,\"sub_county\":\"Sample East\",\"admin_status\":\"active\",\"phone\":\"+254700000000\","
            + "\"can_initiate_referrals\":true,\"can_receive_referrals\":false,"
            + "\"can_receive_maternal_emergencies\":false,\"contacts\":[],"
            + "\"capabilities\":[{\"capability\":\"bemonc\",\"declared\":true,\"verification_status\":\"verified\"}],"
            + "\"readiness\":{\"blood_transfusion\":{\"status\":\"available\",\"effective_status\":\"unknown\","
            + "\"is_stale\":true,\"last_updated\":\"2026-03-01T00:00:00Z\",\"updated_by\":\"Sample Matron\"}}}";

    private MockWebServer server;
    private SessionManager sessions;
    private DataChangeBus bus;
    private ApiBackend backend;
    private final List<ReferralChange> published = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, MockResponse> routes = Collections.synchronizedMap(new LinkedHashMap<>());

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                String key = request.getMethod() + " " + request.getPath();
                MockResponse response = routes.get(key);
                return response != null ? response : new MockResponse().setResponseCode(404).setBody("{}");
            }
        });
        server.start();
        sessions = new SessionManager(null, Runnable::run);
        bus = new DataChangeBus(Runnable::run);
        bus.addListener(new DataChangeBus.Listener() {
            @Override
            public void onReferralChanged(ReferralChange change) {
                published.add(change);
            }

            @Override
            public void onReadinessChanged(String facilityId) {
            }
        });
        backend = new ApiBackend(server.url("/api/v1/").toString(), sessions, bus, new ReferralTracker(), false);
    }

    @After
    public void tearDown() throws Exception {
        server.shutdown();
    }

    // ------------------------------------------------------------------ helpers

    private static MockResponse json(int code, String body) {
        return new MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body);
    }

    private void route(String methodAndPath, int code, String body) {
        routes.put(methodAndPath, json(code, body));
    }

    /** A token shaped like the backend's: three dot-separated parts with an "exp" claim. */
    private static String jwt(long expiresInSeconds, String label) {
        long exp = System.currentTimeMillis() / 1000 + expiresInSeconds;
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"exp\":" + exp + ",\"jti\":\"" + label + "\"}").getBytes(StandardCharsets.UTF_8));
        return "aGVhZGVy." + payload + ".c2ln";
    }

    private static <T> Result<T> await(Consumer<ResultCallback<T>> call) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Result<T>> holder = new AtomicReference<>();
        call.accept(result -> {
            holder.set(result);
            done.countDown();
        });
        assertTrue("no answer within 10 s", done.await(10, TimeUnit.SECONDS));
        return holder.get();
    }

    private void signedIn(String access) {
        Session session = TokenManager.newSession(access, "refresh-token", "u1", "nurse@example.invalid");
        sessions.setSession(session);
        Profile profile = GsonFactory.create().fromJson(ME, Profile.class);
        profile.homeFacility = GsonFactory.create().fromJson(FACILITY, Facility.class);
        sessions.setProfile(profile);
    }

    private RecordedRequest take() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull("expected another request", request);
        return request;
    }

    private static JsonObject body(RecordedRequest request) {
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    private static String referralJson(String status, String receiving) {
        return "{\"id\":\"" + REFERRAL_ID + "\",\"reference\":\"REF-0001\",\"patient_reference\":\"KDHC-0042\","
                + "\"emergency_category\":\"postpartum_haemorrhage\",\"referring_facility\":\"" + FACILITY_ID + "\","
                + "\"referring_facility_name\":\"Sample Health Centre\",\"receiving_facility\":"
                + (receiving == null ? "null" : "\"" + receiving + "\"") + ",\"status\":\"" + status + "\","
                + "\"submitted_at\":\"2026-03-01T10:00:00Z\",\"updated_at\":\"2026-03-01T10:00:00Z\","
                + "\"is_escalated\":false}";
    }

    // ------------------------------------------------------------------ sign-in

    @Test
    public void signInStoresTheSessionAndLoadsProfileAndFacility() throws Exception {
        String access = jwt(1800, "a");
        route("POST /api/v1/auth/login/", 200, "{\"refresh\":\"r1\",\"access\":\"" + access
                + "\",\"user\":{\"id\":\"u1\",\"email\":\"nurse@example.invalid\"}}");
        route("GET /api/v1/auth/me/", 200, ME);
        route("GET /api/v1/facilities/" + FACILITY_ID + "/", 200, FACILITY);

        Result<Profile> result = await(cb -> backend.auth.signIn("nurse@example.invalid", "secret", cb));

        assertTrue(result.isSuccess());
        Profile profile = result.getData();
        assertEquals("Sample Nurse", profile.fullName);
        assertEquals(FACILITY_ID, profile.facilityId);
        assertTrue(profile.canInitiate());
        assertFalse(profile.canReceive());
        assertFalse(profile.canDecide());
        assertTrue(profile.canUpdateReadiness());
        assertEquals("r1", sessions.getSession().refreshToken);
        assertNotNull(sessions.getProfile());

        RecordedRequest login = take();
        assertNull("the sign-in request must not carry a token", login.getHeader("Authorization"));
        JsonObject sent = body(login);
        assertEquals("nurse@example.invalid", sent.get("email").getAsString());
        assertEquals("secret", sent.get("password").getAsString());
        assertEquals("Bearer " + access, take().getHeader("Authorization"));
    }

    @Test
    public void wrongPasswordIsUnauthorizedAndLeavesNoSession() throws Exception {
        route("POST /api/v1/auth/login/", 401,
                "{\"detail\":\"No active account found with the given credentials\"}");

        Result<Profile> result = await(cb -> backend.auth.signIn("nurse@example.invalid", "wrong", cb));

        assertEquals(AppError.Kind.UNAUTHORIZED, result.getError().getKind());
        assertNull(sessions.getSession());
    }

    @Test
    public void aCountyAccountIsTurnedAwayAndSignedOut() throws Exception {
        route("POST /api/v1/auth/login/", 200, "{\"refresh\":\"r1\",\"access\":\"" + jwt(1800, "a") + "\"}");
        route("GET /api/v1/auth/me/", 200, "{\"id\":\"u2\",\"role\":\"county_referral_coordinator\","
                + "\"facility\":null,\"permissions\":{\"is_county_user\":true}}");

        Result<Profile> result = await(cb -> backend.auth.signIn("county@example.invalid", "secret", cb));

        assertEquals(AppError.Kind.ACCOUNT_NOT_SET_UP, result.getError().getKind());
        assertNull(sessions.getSession());
        assertNull(sessions.getProfile());
    }

    // ------------------------------------------------------------------ tokens

    @Test
    public void anExpiredAccessTokenIsRefreshedBeforeTheRequestIsSent() throws Exception {
        signedIn(jwt(-10, "old"));
        String fresh = jwt(1800, "new");
        route("POST /api/v1/auth/refresh/", 200, "{\"access\":\"" + fresh + "\"}");
        route("GET /api/v1/referrals/?page=1", 200, "{\"count\":0,\"next\":null,\"results\":[]}");

        Result<List<Referral>> result = await(cb -> backend.referrals.listReferrals(cb));

        assertTrue(result.isSuccess());
        RecordedRequest refresh = take();
        assertEquals("/api/v1/auth/refresh/", refresh.getPath());
        assertEquals("refresh-token", body(refresh).get("refresh").getAsString());
        assertEquals("Bearer " + fresh, take().getHeader("Authorization"));
        assertEquals("the refresh token is kept when the server does not rotate it",
                "refresh-token", sessions.getSession().refreshToken);
    }

    @Test
    public void aRejectedTokenIsRefreshedOnceAndTheRequestRetried() throws Exception {
        String stale = jwt(1800, "revoked");
        String fresh = jwt(1800, "new");
        signedIn(stale);
        route("POST /api/v1/auth/refresh/", 200, "{\"access\":\"" + fresh + "\"}");
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().endsWith("/auth/refresh/")) {
                    return routes.get("POST /api/v1/auth/refresh/");
                }
                return ("Bearer " + fresh).equals(request.getHeader("Authorization"))
                        ? json(200, "{\"count\":0,\"next\":null,\"results\":[]}")
                        : json(401, "{\"detail\":\"Given token not valid for any token type\"}");
            }
        });

        Result<List<Referral>> result = await(cb -> backend.referrals.listReferrals(cb));

        assertTrue(result.isSuccess());
        assertEquals(3, server.getRequestCount());
        assertEquals(fresh, sessions.getSession().accessToken);
    }

    @Test
    public void whenTheRefreshTokenIsRefusedTheUserIsSignedOut() throws Exception {
        signedIn(jwt(-10, "old"));
        route("POST /api/v1/auth/refresh/", 401, "{\"detail\":\"Token is invalid or expired\"}");
        route("GET /api/v1/referrals/?page=1", 401, "{\"detail\":\"Authentication credentials were not provided.\"}");

        Result<List<Referral>> result = await(cb -> backend.referrals.listReferrals(cb));

        assertEquals(AppError.Kind.UNAUTHORIZED, result.getError().getKind());
        assertNull(sessions.getSession());
    }

    // ------------------------------------------------------------------ referrals

    @Test
    public void theReferralListFollowsPagesAndReportsChangesMadeElsewhere() throws Exception {
        signedIn(jwt(1800, "a"));
        String second = REFERRAL_ID.replace('3', '4');
        route("GET /api/v1/referrals/?page=1", 200, "{\"count\":2,\"next\":\"http://x/api/v1/referrals/?page=2\","
                + "\"results\":[" + referralJson("awaiting_response", OTHER_FACILITY_ID) + "]}");
        route("GET /api/v1/referrals/?page=2", 200, "{\"count\":2,\"next\":null,\"results\":["
                + referralJson("completed", OTHER_FACILITY_ID).replace(REFERRAL_ID, second) + "]}");

        Result<List<Referral>> first = await(cb -> backend.referrals.listReferrals(cb));

        assertEquals(2, first.getData().size());
        Referral referral = first.getData().get(0);
        assertEquals("KDHC-0042", referral.patientReference);
        assertEquals(ReferralStatus.AWAITING_RESPONSE, referral.referralStatus());
        assertEquals(OTHER_FACILITY_ID, referral.receivingFacilityId);
        assertTrue("the first read is only a baseline", published.isEmpty());

        route("GET /api/v1/referrals/?page=1", 200, "{\"count\":1,\"next\":null,\"results\":["
                + referralJson("accepted", OTHER_FACILITY_ID) + "]}");
        ApiBackendTest.<List<Referral>>await(cb -> backend.referrals.listReferrals(cb));

        assertEquals(1, published.size());
        assertEquals(ReferralChange.Type.UPDATED, published.get(0).type);
        assertFalse(published.get(0).local);
        assertEquals(ReferralStatus.ACCEPTED, published.get(0).referral.referralStatus());
    }

    @Test
    public void creatingAReferralSendsAReferenceAndNeverAName() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/", 201, referralJson("awaiting_response", OTHER_FACILITY_ID));
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "  KDHC-0042 ";
        draft.patientAge = 27;
        draft.pregnancyStatus = "postpartum";
        draft.emergencyType = "postpartum_haemorrhage";
        draft.urgency = "critical";
        draft.bpSystolic = 88;
        draft.bpDiastolic = 52;
        draft.clinicalNotes = "Delivered 40 minutes ago, heavy bleeding.";
        draft.interventions = "Oxytocin 10 IU";
        draft.requiredResources = new ArrayList<>(Arrays.asList("blood_transfusion", "operating_theatre"));
        draft.receivingFacilityId = OTHER_FACILITY_ID;

        Result<Referral> result = await(cb -> backend.referrals.createReferral(draft, cb));

        assertTrue(result.isSuccess());
        JsonObject sent = body(take());
        assertEquals("KDHC-0042", sent.get("patient_reference").getAsString());
        assertEquals(FACILITY_ID, sent.get("referring_facility").getAsString());
        assertEquals(OTHER_FACILITY_ID, sent.get("receiving_facility").getAsString());
        assertEquals("postpartum_haemorrhage", sent.get("emergency_category").getAsString());
        assertEquals("Delivered 40 minutes ago, heavy bleeding.", sent.get("original_notes").getAsString());
        assertEquals("Oxytocin 10 IU", sent.get("interventions_documented").getAsString());
        assertEquals(2, sent.getAsJsonArray("required_resources").size());
        JsonObject observations = sent.getAsJsonObject("clinical_observations");
        assertEquals(27, observations.get("age_years").getAsInt());
        assertEquals(88, observations.get("bp_systolic").getAsInt());
        assertEquals("critical", observations.get("urgency").getAsString());
        assertFalse(sent.get("clinician_confirmed").getAsBoolean());
        assertFalse(sent.has("ai_structured_notes") && !sent.get("ai_structured_notes").isJsonNull());
        for (String key : sent.keySet()) {
            assertFalse(key, key.contains("name"));
        }
        assertEquals(1, published.size());
        assertTrue("a change made here is marked local", published.get(0).local);
    }

    @Test
    public void anAttachedAiSummaryIsSentAsClinicianConfirmed() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/", 201, referralJson("awaiting_response", OTHER_FACILITY_ID));
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "KDHC-0042";
        draft.emergencyType = "other";
        draft.clinicalNotes = "Notes long enough to send.";
        draft.receivingFacilityId = OTHER_FACILITY_ID;
        draft.structuredNote = new StructuredNote();
        draft.structuredNote.situation = "Bleeding after delivery.";
        draft.structuredNote.generatedBy = StructuredNote.SOURCE_AI;

        ApiBackendTest.<Referral>await(cb -> backend.referrals.createReferral(draft, cb));

        JsonObject sent = body(take());
        assertTrue(sent.get("clinician_confirmed").getAsBoolean());
        assertEquals("Bleeding after delivery.",
                sent.getAsJsonObject("ai_structured_notes").get("situation").getAsString());
    }

    @Test
    public void decliningSendsTheCodedReasonAndTheWrittenOne() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/" + REFERRAL_ID + "/decision/", 200, referralJson("declined", FACILITY_ID));

        Result<Referral> result = await(cb ->
                backend.referrals.decline(REFERRAL_ID, "blood_unavailable", " No blood today ", cb));

        assertEquals(ReferralStatus.DECLINED, result.getData().referralStatus());
        JsonObject sent = body(take());
        assertEquals("declined", sent.get("decision").getAsString().toLowerCase());
        assertEquals("blood_unavailable", sent.get("decline_reason").getAsString());
        assertEquals("No blood today", sent.get("reason").getAsString());
    }

    @Test
    public void answeringAReferralSomeoneElseAlreadyAnsweredIsAConflict() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/" + REFERRAL_ID + "/decision/", 400,
                "[\"Referral is 'accepted', not awaiting a response.\"]");

        Result<Referral> result = await(cb -> backend.referrals.accept(REFERRAL_ID, null, cb));

        assertEquals(AppError.Kind.CONFLICT, result.getError().getKind());
        assertTrue(published.isEmpty());
    }

    @Test
    public void escalationAndRerouteUseTheirOwnEndpoints() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/" + REFERRAL_ID + "/status/", 200, referralJson("escalated", null));
        route("POST /api/v1/referrals/" + REFERRAL_ID + "/reroute/", 200,
                referralJson("awaiting_response", OTHER_FACILITY_ID));

        ApiBackendTest.<Referral>await(cb -> backend.referrals.escalate(REFERRAL_ID, EscalationReason.NO_RESPONSE, "No answer", cb));
        JsonObject status = body(take());
        assertEquals("escalated", status.get("status").getAsString());
        assertEquals("no_response", status.get("escalation_reason").getAsString());

        Result<Referral> rerouted = await(cb -> backend.referrals.reroute(REFERRAL_ID, OTHER_FACILITY_ID, cb));
        assertEquals(OTHER_FACILITY_ID, body(take()).get("receiving_facility").getAsString());
        assertEquals(ReferralStatus.AWAITING_RESPONSE, rerouted.getData().referralStatus());
    }

    // ------------------------------------------------------------------ facilities and AI

    @Test
    public void staleReadinessIsReadAsUnknownNeverAsAvailable() throws Exception {
        signedIn(jwt(1800, "a"));
        route("GET /api/v1/facilities/" + FACILITY_ID + "/", 200, FACILITY);

        Facility facility = ApiBackendTest.<Facility>await(cb -> backend.facilities.getFacility(FACILITY_ID, cb))
                .getData();

        assertEquals(ReadinessStatus.UNKNOWN, facility.readinessOf(ReadinessResource.BLOOD_TRANSFUSION));
        assertTrue(facility.cell(ReadinessResource.BLOOD_TRANSFUSION).isStale);
        assertEquals(ReadinessStatus.UNKNOWN, facility.readinessOf(ReadinessResource.OPERATING_THEATRE));
        assertEquals(Collections.singletonList("bemonc"), facility.verifiedCapabilityKeys());
    }

    @Test
    public void matchingAsksTheServerAndKeepsItsAnswer() throws Exception {
        signedIn(jwt(1800, "a"));
        route("GET /api/v1/referrals/match/?required_capabilities=blood_transfusion%2Coperating_theatre"
                        + "&emergency_category=postpartum_haemorrhage&allow_limited=true", 200,
                "{\"results\":[{\"facility\":\"" + OTHER_FACILITY_ID + "\",\"name\":\"Sample Hospital\",\"level\":5,"
                        + "\"sub_county\":\"Sample West\",\"verified_capabilities\":[\"blood_transfusion\"],"
                        + "\"readiness\":{\"blood_transfusion\":{\"status\":\"limited\","
                        + "\"last_updated\":\"2026-03-01T09:00:00Z\"}}}]}");

        Result<List<FacilityMatch>> result = await(cb -> backend.facilities.matchFacilities(
                Arrays.asList("blood_transfusion", "operating_theatre"), "postpartum_haemorrhage", true, cb));

        assertTrue(String.valueOf(server.takeRequest(1, TimeUnit.SECONDS).getPath()), result.isSuccess());
        FacilityMatch match = result.getData().get(0);
        assertEquals(OTHER_FACILITY_ID, match.facilityId);
        assertEquals(1, match.limitedCount());
        assertEquals(ReadinessStatus.LIMITED, match.statusOf(ReadinessResource.BLOOD_TRANSFUSION));
    }

    @Test
    public void noteStructuringSendsOnlyTheNotesAndTheLanguage() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/draft-ai/", 200, "{\"ai_structured_notes\":{\"situation\":\"PPH\","
                + "\"background\":\"G3P2\",\"observations\":\"BP 88/52\"},\"missing_fields\":[\"pulse\"],"
                + "\"bilingual_summary\":{\"en\":\"Bleeding\",\"sw\":\"Anavuja damu\"}}");

        Result<StructuredNote> result = await(cb ->
                backend.notes.structure("Anavuja damu sana", NoteStructurer.LANGUAGE_KISWAHILI, cb));

        JsonObject sent = body(take());
        assertEquals(2, sent.size());
        assertEquals("Anavuja damu sana", sent.get("raw_notes").getAsString());
        assertEquals("sw", sent.get("language").getAsString());
        StructuredNote note = result.getData();
        assertEquals("PPH", note.situation);
        assertEquals("BP 88/52", note.observations);
        assertEquals(Collections.singletonList("pulse"), note.missingFields);
        assertEquals("Anavuja damu", note.summarySw);
        assertFalse(note.isDemo());
    }

    @Test
    public void whenTheAiServiceIsDownTheErrorSaysUnavailable() throws Exception {
        signedIn(jwt(1800, "a"));
        route("POST /api/v1/referrals/draft-ai/", 503, "{\"code\":\"ai_unavailable\",\"detail\":\"not configured\"}");

        Result<StructuredNote> result = await(cb ->
                backend.notes.structure("Some notes here", NoteStructurer.LANGUAGE_ENGLISH, cb));

        assertEquals(AppError.Kind.UNAVAILABLE, result.getError().getKind());
    }
}
