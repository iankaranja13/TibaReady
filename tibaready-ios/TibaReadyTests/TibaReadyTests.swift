import XCTest
@testable import TibaReady

final class ExtractorTests: XCTestCase {
    /// The read-aloud script in DEMO_SCRIPT.md must fill in every field it promises.
    func testDemoScriptFillsTheForm() {
        let script = """
        This patient is 27 years old. She delivered 40 minutes ago and has a postpartum haemorrhage. \
        She is still bleeding heavily. Blood pressure 88 over 52. Pulse 128. Temperature 36.8. \
        Oxygen saturation 94 percent. Respiratory rate 24. I have given oxytocin and started IV fluids. \
        This is critical. She needs blood and theatre.
        """
        let read = DemoReferralExtractor.fromSpeech(script)
        XCTAssertEqual(read.observations.age, 27)
        XCTAssertEqual(read.observations.pregnancyStatus, .postpartum)
        XCTAssertEqual(read.emergency, .pph)
        XCTAssertEqual(read.observations.urgency, .critical)
        XCTAssertEqual(read.observations.bpSystolic, 88)
        XCTAssertEqual(read.observations.bpDiastolic, 52)
        XCTAssertEqual(read.observations.pulse, 128)
        XCTAssertEqual(read.observations.respRate, 24)
        XCTAssertEqual(read.observations.temperature, 36.8)
        XCTAssertEqual(read.observations.spo2, 94)
        XCTAssertNil(read.observations.gestationWeeks)
        XCTAssertEqual(read.clinicalNotes, script)
    }

    /// The way the phone tends to write the same words: "27-year-old", "88/52".
    func testPhoneStyleTranscript() {
        let read = DemoReferralExtractor.fromSpeech("27-year-old, 36 weeks, eclampsia, BP 172/114, heart rate 104, urgent")
        XCTAssertEqual(read.observations.age, 27)
        XCTAssertEqual(read.observations.gestationWeeks, 36)
        XCTAssertEqual(read.emergency, .eclampsia)
        XCTAssertEqual(read.observations.pregnancyStatus, .antenatal)
        XCTAssertEqual(read.observations.bpSystolic, 172)
        XCTAssertEqual(read.observations.pulse, 104)
        XCTAssertEqual(read.observations.urgency, .urgent)
    }

    func testNothingRecognisedIsEmpty() {
        let read = DemoReferralExtractor.fromSpeech("Please come quickly")
        XCTAssertTrue(read.isEmpty)
        XCTAssertTrue(DraftPrefill.draft(from: read, source: .speech).captureUnread)
    }

    /// Text as it comes off the sample note, with labels and values on separate lines.
    func testScannedSampleNote() {
        let text = """
        MATERNAL EMERGENCY REFERRAL NOTE
        Patient reference
        SYN-PPH-2026-001
        Age
        27 yrs
        Pregnancy status
        Postpartum
        Gravida / Parity
        G3 P3
        Emergency
        Postpartum haemorrhage (PPH)
        Urgency
        CRITICAL
        Blood pressure
        Pulse
        88 / 52
        128 bpm
        Resp rate
        Temperature
        SpO2
        Time
        14:20
        Clinical notes
        Delivered 40 min ago. Heavy bleeding, estimated 900 ml.
        """
        let read = DemoReferralExtractor.fromScan(text)
        XCTAssertEqual(read.observations.age, 27)
        XCTAssertEqual(read.observations.pregnancyStatus, .postpartum)
        XCTAssertEqual(read.observations.gravida, 3)
        XCTAssertEqual(read.observations.parity, 3)
        XCTAssertEqual(read.emergency, .pph)
        XCTAssertEqual(read.observations.urgency, .critical)
        XCTAssertEqual(read.observations.bpSystolic, 88)
        XCTAssertEqual(read.observations.bpDiastolic, 52)
        XCTAssertEqual(read.observations.pulse, 128)
        // "SpO2 ... Time 14:20" must not be read as a saturation of 14.
        XCTAssertNil(read.observations.spo2)
        XCTAssertNil(read.observations.temperature)
    }

    func testNoteStructurerSortsSentences() {
        let note = DemoNoteStructurer.structure("Delivered 40 min ago. BP 88/52, pulse 128. Previous caesarean. Oxytocin given.")
        XCTAssertTrue(note.isDemo)
        XCTAssertEqual(note.observations, "BP 88/52, pulse 128.")
        XCTAssertEqual(note.background, "Previous caesarean.")
        XCTAssertEqual(note.situation, "Delivered 40 min ago. Oxytocin given.")
        XCTAssertEqual(note.missingFields, ["Gestation"])
    }
}

final class RulesTests: XCTestCase {
    func testValidatorRequiresReferenceAndPairsBloodPressure() {
        var draft = ReferralDraft()
        XCTAssertEqual(DraftValidator.validatePatient(draft)[.patientReference], "Required")
        draft.patientReference = "MHC-1"
        draft.observations.age = 27
        draft.observations.pregnancyStatus = .postpartum
        draft.observations.urgency = .critical
        draft.emergency = .pph
        XCTAssertTrue(DraftValidator.validatePatient(draft).isEmpty)

        draft.observations.bpSystolic = 88
        draft.clinicalNotes = "Heavy bleeding after delivery."
        XCTAssertNotNil(DraftValidator.validateClinical(draft)[.bloodPressure])
        draft.observations.bpDiastolic = 52
        XCTAssertTrue(DraftValidator.validateClinical(draft).isEmpty)
        XCTAssertNotNil(DraftValidator.validateFacility(draft)[.facility])
    }

    func testStaleReadinessCountsAsUnknown() {
        let now = Date()
        let fresh = ReadinessCell(status: .available, lastUpdated: now.addingTimeInterval(-3600))
        let old = ReadinessCell(status: .available, lastUpdated: now.addingTimeInterval(-13 * 3600))
        let never = ReadinessCell(status: .available, lastUpdated: nil)
        XCTAssertEqual(fresh.effective(now: now), .available)
        XCTAssertEqual(old.effective(now: now), .unknown)
        XCTAssertTrue(old.isStale(now: now))
        XCTAssertEqual(never.effective(now: now), .unknown)
    }
}

@MainActor
final class DemoBackendTests: XCTestCase {
    private func backend() -> DemoBackend {
        DemoBackend(latency: .zero, simulatedResponseDelay: nil)
    }

    private func draft(to facilityIds: [String]) -> ReferralDraft {
        var draft = ReferralDraft()
        draft.patientReference = "TEST-001"
        draft.emergency = .pph
        draft.observations.urgency = .critical
        draft.clinicalNotes = "Heavy bleeding after delivery."
        draft.requiredResources = [.operatingTheatre, .obstetricServices]
        draft.receivingFacilityIds = facilityIds
        return draft
    }

    func testMatchingLeavesOutStaleAndUnavailableFacilities() async throws {
        let backend = backend()
        _ = try await backend.signIn(as: .referringNurse)

        // Blood at the maternity hospital was reported 26 hours ago, so it does not count.
        let needingBlood = try await backend.matchFacilities(needs: [.bloodTransfusion, .operatingTheatre], allowLimited: true)
        XCTAssertEqual(needingBlood.map(\.id), [DemoBackend.countyHospitalId])

        // Theatre is unavailable at the sub-county hospital.
        let needingTheatre = try await backend.matchFacilities(needs: [.operatingTheatre], allowLimited: true)
        XCTAssertEqual(Set(needingTheatre.map(\.id)), [DemoBackend.countyHospitalId, DemoBackend.maternityId])

        // Critical care at the county hospital is only limited.
        let strict = try await backend.matchFacilities(needs: [.criticalCare], allowLimited: false)
        XCTAssertTrue(strict.isEmpty)
    }

    func testFullJourneyAcrossBothFacilities() async throws {
        let backend = backend()
        _ = try await backend.signIn(as: .referringNurse)
        let created = try await backend.createReferral(draft(to: [DemoBackend.countyHospitalId]))
        XCTAssertEqual(created.status, .awaitingResponse)

        // The nurse cannot accept their own referral.
        do {
            _ = try await backend.accept(id: created.id, note: "")
            XCTFail("The referring facility must not be able to accept")
        } catch let error as AppError {
            XCTAssertEqual(error.kind, .forbidden)
        }

        _ = try await backend.signIn(as: .receivingDoctor)
        let accepted = try await backend.accept(id: created.id, note: "Come to theatre")
        XCTAssertEqual(accepted.status, .accepted)

        // Arrival cannot be recorded before the patient has left.
        do {
            _ = try await backend.updateStatus(id: created.id, to: .arrived, note: nil)
            XCTFail("Arrival must wait for transport")
        } catch let error as AppError {
            XCTAssertEqual(error.kind, .conflict)
        }

        _ = try await backend.signIn(as: .referringNurse)
        _ = try await backend.updateStatus(id: created.id, to: .transferred, note: nil)
        _ = try await backend.updateStatus(id: created.id, to: .inTransit, note: nil)
        _ = try await backend.signIn(as: .receivingDoctor)
        _ = try await backend.updateStatus(id: created.id, to: .arrived, note: nil)
        let done = try await backend.updateStatus(id: created.id, to: .completed, note: nil)
        XCTAssertEqual(done.status, .completed)
        XCTAssertEqual(done.events.last?.type, .completed)
    }

    func testDeclineNeedsAReasonAndAllowsReroute() async throws {
        let backend = backend()
        _ = try await backend.signIn(as: .referringNurse)
        let created = try await backend.createReferral(draft(to: [DemoBackend.countyHospitalId]))
        _ = try await backend.signIn(as: .receivingDoctor)
        do {
            _ = try await backend.decline(id: created.id, reason: .theatreUnavailable, note: " ")
            XCTFail("A decline without a reason must be refused")
        } catch let error as AppError {
            XCTAssertEqual(error.kind, .validation)
        }
        let declined = try await backend.decline(id: created.id, reason: .theatreUnavailable, note: "Theatre in use")
        XCTAssertEqual(declined.status, .declined)

        _ = try await backend.signIn(as: .referringNurse)
        let rerouted = try await backend.reroute(id: created.id, to: DemoBackend.maternityId)
        XCTAssertEqual(rerouted.status, .awaitingResponse)
        XCTAssertEqual(rerouted.receivingFacilityId, DemoBackend.maternityId)
        XCTAssertEqual(rerouted.declinedFacilityIds, [DemoBackend.countyHospitalId])
    }

    func testAskingSeveralFirstToAcceptWins() async throws {
        let backend = backend()
        var remoteChanges: [ReferralChange] = []
        backend.onReferralChange = { change in
            if !change.local { remoteChanges.append(change) }
        }
        let nurse = try await backend.signIn(as: .referringNurse)
        let created = try await backend.createReferral(
            draft(to: [DemoBackend.countyHospitalId, DemoBackend.maternityId]))
        XCTAssertTrue(created.isAwaitingSeveral)
        XCTAssertEqual(created.askedFacilityNames?.count, 2)

        // The county hospital never answers by itself, so the maternity hospital accepts.
        backend.simulateAcceptance(of: created.id)
        XCTAssertEqual(remoteChanges.count, 1)
        let accepted = try await backend.referral(id: created.id)
        XCTAssertEqual(accepted.status, .accepted)
        XCTAssertEqual(accepted.receivingFacilityId, DemoBackend.maternityId)
        XCTAssertEqual(accepted.releasedFacilityNames?.count, 1)
        XCTAssertEqual(ReferralAlerts.title(for: accepted, viewer: nurse),
                       "Accepted by Tumaini Maternity Hospital (sample)")

        // The doctor at the county hospital is told they are no longer needed and cannot accept.
        let doctor = try await backend.signIn(as: .receivingDoctor)
        let released = try await backend.referral(id: created.id)
        XCTAssertTrue(released.acceptedElsewhere)
        XCTAssertTrue(ReferralPolicy.allowedActions(profile: doctor, referral: released).isEmpty)
        do {
            _ = try await backend.accept(id: created.id, note: "")
            XCTFail("A released facility must not be able to accept")
        } catch let error as AppError {
            XCTAssertEqual(error.kind, .conflict)
        }
    }

    func testListTabsForEachSide() async throws {
        let backend = backend()
        let nurse = try await backend.signIn(as: .referringNurse)
        let sent = try await backend.listReferrals()
        XCTAssertEqual(ReferralFilter.tabs(for: nurse), [.active, .closed])
        XCTAssertEqual(ReferralFilter.active.apply(sent, facilityId: nurse.facilityId).count, 4)
        XCTAssertEqual(ReferralFilter.closed.apply(sent, facilityId: nurse.facilityId).count, 1)

        let doctor = try await backend.signIn(as: .receivingDoctor)
        let incoming = try await backend.listReferrals()
        XCTAssertEqual(ReferralFilter.tabs(for: doctor), [.needsResponse, .expected, .sent, .history])
        XCTAssertEqual(ReferralFilter.needsResponse.apply(incoming, facilityId: doctor.facilityId).count, 1)
        XCTAssertEqual(ReferralFilter.expected.apply(incoming, facilityId: doctor.facilityId).count, 2)
    }

    func testReadinessUpdateMakesAFacilityEligible() async throws {
        let backend = backend()
        _ = try await backend.signIn(as: .receivingDoctor)
        let updated = try await backend.updateReadiness([.criticalCare: .available])
        XCTAssertEqual(updated.readiness(of: .criticalCare), .available)
        _ = try await backend.signIn(as: .referringNurse)
        let strict = try await backend.matchFacilities(needs: [.criticalCare], allowLimited: false)
        XCTAssertEqual(strict.map(\.id), [DemoBackend.countyHospitalId])
    }
}

final class ScanTests: XCTestCase {
    /// Reads the printed sample note with the same on-device text recognition the Scan
    /// screen uses, then checks the form fields that come out of it.
    func testSampleNoteIsReadFromItsPicture() async throws {
        let url = try XCTUnwrap(Bundle(for: ScanTests.self).url(forResource: "sample-referral-note", withExtension: "png"))
        let image = try XCTUnwrap(UIImage(contentsOfFile: url.path))
        let text = await NoteReader.text(in: image)
        print("RECOGNISED TEXT >>>\n\(text)\n<<<")
        let read = DemoReferralExtractor.fromScan(text)
        XCTAssertEqual(read.observations.age, 27)
        XCTAssertEqual(read.observations.pregnancyStatus, .postpartum)
        XCTAssertEqual(read.emergency, .pph)
        XCTAssertEqual(read.observations.urgency, .critical)
        XCTAssertEqual(read.observations.bpSystolic, 88)
        XCTAssertEqual(read.observations.bpDiastolic, 52)
        XCTAssertEqual(read.observations.pulse, 128)
        XCTAssertNil(read.observations.spo2)
    }
}
