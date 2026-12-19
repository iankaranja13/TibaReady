package com.tibaready.app.data.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.core.AppError;
import com.tibaready.app.core.Result;
import com.tibaready.app.core.ResultCallback;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.FacilityMatch;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.model.ReferralDraft;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.repo.AuthRepository.DemoUser;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.session.SessionManager;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** The demo backend must refuse what the real one refuses, or the demo teaches the wrong workflow. */
public class DemoBackendTest {

    private DemoBackend demo;

    @Before
    public void setUp() {
        SessionManager sessions = new SessionManager(null, Runnable::run);
        demo = new DemoBackend(sessions, new DataChangeBus(Runnable::run), null);
    }

    private static <T> Result<T> call(Consumer<ResultCallback<T>> action) {
        AtomicReference<Result<T>> holder = new AtomicReference<>();
        action.accept(holder::set);
        assertNotNull("demo results are delivered synchronously in tests", holder.get());
        return holder.get();
    }

    private void as(DemoUser user) {
        assertTrue(DemoBackendTest.<com.tibaready.app.data.model.Profile>call(cb -> demo.auth.signInDemo(user, cb))
                .isSuccess());
    }

    private Referral sendToCountyHospital() {
        as(DemoUser.REFERRING_NURSE);
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "TEST-001";
        draft.emergencyType = "postpartum_haemorrhage";
        draft.clinicalNotes = "Heavy bleeding after delivery.";
        draft.requiredResources = new ArrayList<>(Collections.singletonList("blood_transfusion"));
        draft.receivingFacilityId = DemoBackend.FACILITY_COUNTY_HOSPITAL;
        Result<Referral> created = call(cb -> demo.referralRepository.createReferral(draft, cb));
        assertTrue(created.isSuccess());
        return created.getData();
    }

    private Result<Referral> status(String id, ReferralStatus status) {
        return call(cb -> demo.referralRepository.updateStatus(id, status, null, cb));
    }

    @Test
    public void aNewReferralAwaitsAnAnswerAndIsNotAccepted() {
        Referral referral = sendToCountyHospital();

        assertEquals(ReferralStatus.AWAITING_RESPONSE, referral.referralStatus());
        assertEquals("TEST-001", referral.patientReference);
    }

    @Test
    public void thePatientCannotBeMovedBeforeTheReceivingFacilityAccepts() {
        Referral referral = sendToCountyHospital();

        Result<Referral> moved = status(referral.id, ReferralStatus.TRANSFERRED);

        assertFalse(moved.isSuccess());
        assertEquals(AppError.Kind.CONFLICT, moved.getError().getKind());
    }

    @Test
    public void theReferringFacilityCannotAcceptItsOwnReferral() {
        Referral referral = sendToCountyHospital();

        Result<Referral> accepted = call(cb -> demo.referralRepository.accept(referral.id, null, cb));

        assertFalse(accepted.isSuccess());
    }

    @Test
    public void theWholeJourneyRunsInOrderAcrossBothFacilities() {
        Referral referral = sendToCountyHospital();

        as(DemoUser.RECEIVING_DOCTOR);
        assertEquals(ReferralStatus.ACCEPTED, DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.accept(referral.id, "Theatre ready", cb)).getData().referralStatus());
        assertFalse("arrival cannot be recorded before the patient has left",
                status(referral.id, ReferralStatus.ARRIVED).isSuccess());

        as(DemoUser.REFERRING_NURSE);
        assertEquals(ReferralStatus.TRANSFERRED, status(referral.id, ReferralStatus.TRANSFERRED).getData().referralStatus());
        assertEquals(ReferralStatus.IN_TRANSIT, status(referral.id, ReferralStatus.IN_TRANSIT).getData().referralStatus());
        assertFalse("only the receiving facility records arrival",
                status(referral.id, ReferralStatus.ARRIVED).isSuccess());

        as(DemoUser.RECEIVING_DOCTOR);
        assertEquals(ReferralStatus.ARRIVED, status(referral.id, ReferralStatus.ARRIVED).getData().referralStatus());
        Referral done = status(referral.id, ReferralStatus.COMPLETED).getData();
        assertEquals(ReferralStatus.COMPLETED, done.referralStatus());
        assertTrue(done.events.size() >= 5);
    }

    @Test
    public void aDeclineNeedsAReasonAndThenAllowsARerouteButNotBackToTheDecliner() {
        Referral referral = sendToCountyHospital();

        as(DemoUser.RECEIVING_DOCTOR);
        assertFalse(DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.decline(referral.id, "blood_unavailable", " ", cb)).isSuccess());
        Referral declined = DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.decline(referral.id, "blood_unavailable", "No blood today", cb)).getData();
        assertEquals(ReferralStatus.DECLINED, declined.referralStatus());
        assertEquals(Collections.singletonList(DemoBackend.FACILITY_COUNTY_HOSPITAL), declined.declinedFacilityIds());

        as(DemoUser.REFERRING_NURSE);
        Result<Referral> rerouted = call(cb ->
                demo.referralRepository.reroute(referral.id, DemoBackend.FACILITY_MATERNITY, cb));
        assertEquals(ReferralStatus.AWAITING_RESPONSE, rerouted.getData().referralStatus());
        assertEquals(DemoBackend.FACILITY_MATERNITY, rerouted.getData().receivingFacilityId);
    }

    @Test
    public void anAwaitingReferralCanBeEscalatedButNotRerouted() {
        Referral referral = sendToCountyHospital();

        assertFalse(DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.reroute(referral.id, DemoBackend.FACILITY_MATERNITY, cb)).isSuccess());
        Result<Referral> escalated = call(cb ->
                demo.referralRepository.escalate(referral.id, EscalationReason.NO_RESPONSE, null, cb));
        assertEquals(ReferralStatus.ESCALATED, escalated.getData().referralStatus());
    }

    private Referral askCountyHospitalAndMaternity() {
        as(DemoUser.REFERRING_NURSE);
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "TEST-002";
        draft.emergencyType = "postpartum_haemorrhage";
        draft.clinicalNotes = "Heavy bleeding after delivery.";
        draft.receivingFacilityIds = new ArrayList<>(Arrays.asList(
                DemoBackend.FACILITY_COUNTY_HOSPITAL, DemoBackend.FACILITY_MATERNITY));
        draft.receivingFacilityId = DemoBackend.FACILITY_COUNTY_HOSPITAL;
        Result<Referral> created = call(cb -> demo.referralRepository.createReferral(draft, cb));
        assertTrue(created.isSuccess());
        return created.getData();
    }

    @Test
    public void whenSeveralAreAskedTheFirstToAcceptTakesThePatientAndTheRestAreReleased() {
        Referral referral = askCountyHospitalAndMaternity();
        assertTrue(referral.isAwaitingSeveral());
        assertEquals(2, referral.askedFacilityNames.size());

        as(DemoUser.RECEIVING_DOCTOR);
        Referral mine = DemoBackendTest.<Referral>call(cb -> demo.referralRepository.getReferral(referral.id, cb))
                .getData();
        assertEquals("an asked facility sees the request as its own",
                DemoBackend.FACILITY_COUNTY_HOSPITAL, mine.receivingFacilityId);
        Referral accepted = DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.accept(referral.id, null, cb)).getData();

        assertEquals(ReferralStatus.ACCEPTED, accepted.referralStatus());
        assertEquals(DemoBackend.FACILITY_COUNTY_HOSPITAL, accepted.receivingFacilityId);
        assertEquals(1, accepted.releasedFacilityNames.size());
        assertFalse(accepted.acceptedElsewhere);
    }

    @Test
    public void oneOfSeveralDecliningLeavesTheReferralOpenForTheOthers() {
        Referral referral = askCountyHospitalAndMaternity();

        as(DemoUser.RECEIVING_DOCTOR);
        Referral mine = DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.decline(referral.id, "blood_unavailable", "No blood today", cb)).getData();
        assertEquals("the decliner sees its own answer", ReferralStatus.DECLINED, mine.referralStatus());
        assertFalse("and cannot answer twice", DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.accept(referral.id, null, cb)).isSuccess());

        as(DemoUser.REFERRING_NURSE);
        Referral theirs = DemoBackendTest.<Referral>call(cb ->
                demo.referralRepository.getReferral(referral.id, cb)).getData();
        assertEquals(ReferralStatus.AWAITING_RESPONSE, theirs.referralStatus());
        assertEquals(DemoBackend.FACILITY_MATERNITY, theirs.receivingFacilityId);
    }

    @Test
    public void noMoreThanThreeFacilitiesCanBeAskedAtOnce() {
        as(DemoUser.REFERRING_NURSE);
        assertEquals(3, demo.referralRepository.maxFacilitiesPerReferral());
        ReferralDraft draft = new ReferralDraft();
        draft.patientReference = "TEST-003";
        draft.receivingFacilityIds = new ArrayList<>(Arrays.asList("a", "b", "c", "d"));

        assertFalse(DemoBackendTest.<Referral>call(cb -> demo.referralRepository.createReferral(draft, cb)).isSuccess());
    }

    @Test
    public void matchingOffersOnlyFacilitiesReportingTheNeedFreshly() {
        as(DemoUser.REFERRING_NURSE);
        List<String> needs = Arrays.asList("blood_transfusion", "operating_theatre");

        List<FacilityMatch> strict = DemoBackendTest.<List<FacilityMatch>>call(cb ->
                demo.facilityRepository.matchFacilities(needs, null, false, cb)).getData();
        List<FacilityMatch> withLimited = DemoBackendTest.<List<FacilityMatch>>call(cb ->
                demo.facilityRepository.matchFacilities(needs, null, true, cb)).getData();

        assertTrue(withLimited.size() >= strict.size());
        for (FacilityMatch match : strict) {
            assertEquals(ReadinessStatus.AVAILABLE, match.statusOf(ReadinessResource.BLOOD_TRANSFUSION));
            assertEquals(ReadinessStatus.AVAILABLE, match.statusOf(ReadinessResource.OPERATING_THEATRE));
            assertFalse(DemoBackend.FACILITY_HEALTH_CENTRE.equals(match.facilityId));
        }
        for (FacilityMatch match : withLimited) {
            assertFalse(match.statusOf(ReadinessResource.BLOOD_TRANSFUSION) == ReadinessStatus.UNKNOWN);
            assertFalse(match.statusOf(ReadinessResource.BLOOD_TRANSFUSION) == ReadinessStatus.UNAVAILABLE);
        }
    }

    @Test
    public void reportingAResourceUnavailableRemovesTheFacilityFromMatches() {
        as(DemoUser.RECEIVING_DOCTOR);
        Map<ReadinessResource, ReadinessStatus> update = new EnumMap<>(ReadinessResource.class);
        update.put(ReadinessResource.BLOOD_TRANSFUSION, ReadinessStatus.UNAVAILABLE);
        Facility saved = DemoBackendTest.<Facility>call(cb ->
                demo.facilityRepository.updateReadiness(DemoBackend.FACILITY_COUNTY_HOSPITAL, update, cb)).getData();
        assertEquals(ReadinessStatus.UNAVAILABLE, saved.readinessOf(ReadinessResource.BLOOD_TRANSFUSION));
        assertFalse(saved.cell(ReadinessResource.BLOOD_TRANSFUSION).isStale);

        List<FacilityMatch> matches = DemoBackendTest.<List<FacilityMatch>>call(cb ->
                demo.facilityRepository.matchFacilities(Collections.singletonList("blood_transfusion"),
                        null, true, cb)).getData();
        for (FacilityMatch match : matches) {
            assertFalse(DemoBackend.FACILITY_COUNTY_HOSPITAL.equals(match.facilityId));
        }
    }

    @Test
    public void aFacilityCannotChangeAnotherFacilitysReadiness() {
        as(DemoUser.REFERRING_NURSE);
        Map<ReadinessResource, ReadinessStatus> update = new EnumMap<>(ReadinessResource.class);
        update.put(ReadinessResource.BLOOD_TRANSFUSION, ReadinessStatus.AVAILABLE);

        assertFalse(DemoBackendTest.<Facility>call(cb ->
                demo.facilityRepository.updateReadiness(DemoBackend.FACILITY_COUNTY_HOSPITAL, update, cb)).isSuccess());
    }
}
