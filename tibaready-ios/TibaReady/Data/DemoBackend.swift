import Foundation

/// An in-memory stand-in for the TibaReady server, holding sample facilities and referrals.
/// It applies the same rules as the real backend (who may do what, and in which state), so
/// the screens behave as they will against the server. Nothing leaves the phone.
@MainActor
final class DemoBackend: Backend {
    static let healthCentreId = "demo-fac-1"
    static let countyHospitalId = "demo-fac-2"
    static let maternityId = "demo-fac-3"
    static let subCountyId = "demo-fac-4"

    let isDemo = true
    let maxFacilitiesPerReferral = 3
    var onReferralChange: ((ReferralChange) -> Void)?
    var onReadinessChange: (() -> Void)?

    /// Delay before each answer, so loading states are visible as they would be on a network.
    private let latency: Duration
    /// How long after sending before another facility "accepts" by itself. Nil turns this off.
    private let simulatedResponseDelay: Duration?

    private(set) var profile: Profile?
    private var facilities: [String: Facility] = [:]
    private var facilityOrder: [String] = []
    private var referrals: [Referral] = []
    private var sequence = 100
    /// Bumped on reset so that a pending simulated answer from before the reset does nothing.
    private var generation = 0

    init(latency: Duration = .milliseconds(350), simulatedResponseDelay: Duration? = .seconds(9)) {
        self.latency = latency
        self.simulatedResponseDelay = simulatedResponseDelay
        seed(now: Date())
    }

    /// Puts the sample data back to how it was when the app was first opened.
    func reset() {
        generation += 1
        facilities = [:]
        facilityOrder = []
        referrals = []
        sequence = 100
        seed(now: Date())
        if let current = profile, let home = facilities[current.facilityId] {
            profile?.facility = home
        }
    }

    // MARK: - Session

    func signIn(as user: DemoUser) async throws -> Profile {
        await pause()
        let signedIn: Profile
        switch user {
        case .referringNurse:
            signedIn = Profile(id: "demo-user-nurse", fullName: "Sample Nurse", designation: "Registered Nurse",
                               role: "nurse", facility: try stored(Self.healthCentreId))
        case .receivingDoctor:
            signedIn = Profile(id: "demo-user-doctor", fullName: "Sample Obstetrician",
                               designation: "On-call Obstetrician", role: "on_call_obstetrician",
                               facility: try stored(Self.countyHospitalId))
        }
        profile = signedIn
        return signedIn
    }

    func refreshProfile() async throws -> Profile {
        guard var current = profile else { throw AppError(.forbidden) }
        current.facility = try stored(current.facilityId)
        profile = current
        return current
    }

    func signOut() {
        profile = nil
    }

    // MARK: - Facilities

    func receivingFacilities() async throws -> [Facility] {
        await pause()
        return facilityOrder.compactMap { facilities[$0] }
            .filter { $0.canReceiveMaternalEmergencies && $0.isActive && $0.id != profile?.facilityId }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    func facility(id: String) async throws -> Facility {
        try stored(id)
    }

    func matchFacilities(needs: [Capability], allowLimited: Bool) async throws -> [FacilityMatch] {
        await pause()
        guard !needs.isEmpty else {
            throw AppError(.validation, "Choose at least one thing the patient needs.")
        }
        return match(needs: needs, allowLimited: allowLimited, excluding: profile?.facilityId, now: Date())
    }

    /// A facility is eligible only if every needed service is verified there and, for services
    /// with a live readiness line, that line was reported available (or limited, if allowed)
    /// within the last 12 hours.
    func match(needs: [Capability], allowLimited: Bool, excluding: String?, now: Date) -> [FacilityMatch] {
        var matches: [FacilityMatch] = []
        for id in facilityOrder {
            guard let facility = facilities[id], facility.id != excluding,
                  facility.receivesMaternalEmergencies else { continue }
            var eligible = true
            var relevant: [ReadinessResource] = []
            var statuses: [ReadinessResource: ReadinessStatus] = [:]
            for need in needs {
                guard facility.verifiedCapabilities.contains(need) else {
                    eligible = false
                    break
                }
                guard let resource = need.resource else { continue }
                let status = facility.readiness(of: resource, now: now)
                guard status == .available || (allowLimited && status == .limited) else {
                    eligible = false
                    break
                }
                if !relevant.contains(resource) { relevant.append(resource) }
                statuses[resource] = status
            }
            if eligible {
                matches.append(FacilityMatch(facility: facility, relevant: relevant, statuses: statuses))
            }
        }
        // Fewest "limited" lines first, then the higher-level facility, then by name.
        return matches.sorted { a, b in
            if a.limited.count != b.limited.count { return a.limited.count < b.limited.count }
            if a.facility.level != b.facility.level { return a.facility.level > b.facility.level }
            return a.facility.name.localizedCaseInsensitiveCompare(b.facility.name) == .orderedAscending
        }
    }

    func updateReadiness(_ statuses: [ReadinessResource: ReadinessStatus]) async throws -> Facility {
        await pause()
        guard let me = profile, var facility = facilities[me.facilityId] else {
            throw AppError(.forbidden, "You can only update readiness for your own facility.")
        }
        let now = Date()
        for (resource, status) in statuses where status != .unknown {
            facility.readiness[resource] = ReadinessCell(status: status, lastUpdated: now, updatedBy: me.fullName)
        }
        facilities[facility.id] = facility
        profile?.facility = facility
        onReadinessChange?()
        return facility
    }

    // MARK: - Referrals

    func listReferrals() async throws -> [Referral] {
        await pause()
        guard let me = profile else { return [] }
        return referrals.filter { isVisible($0, to: me) }
            .map { view($0, for: me) }
            .sorted { $0.submittedAt > $1.submittedAt }
    }

    func referral(id: String) async throws -> Referral {
        await pause()
        guard let me = profile, let found = referrals.first(where: { $0.id == id }), isVisible(found, to: me) else {
            throw AppError(.notFound)
        }
        return view(found, for: me)
    }

    func createReferral(_ draft: ReferralDraft) async throws -> Referral {
        await pause()
        guard let me = profile, me.canInitiate else {
            throw AppError(.forbidden, "Your facility is not set up to send referrals.")
        }
        let patientReference = draft.patientReference.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !patientReference.isEmpty else {
            throw AppError(.validation, "A patient reference is required.")
        }
        var askIds: [String] = []
        for id in draft.receivingFacilityIds where !askIds.contains(id) {
            askIds.append(id)
        }
        guard askIds.count <= maxFacilitiesPerReferral else {
            throw AppError(.validation, "A referral can ask at most \(maxFacilitiesPerReferral) facilities at once.")
        }

        let now = Date()
        sequence += 1
        var referral = Referral(
            id: "demo-ref-\(sequence)",
            reference: String(format: "REF-DEMO-%03d", sequence),
            patientReference: patientReference,
            emergency: draft.emergency ?? .other,
            referringFacilityId: me.facilityId,
            referringFacilityName: me.facility.name,
            status: .submitted,
            submittedAt: now,
            updatedAt: now
        )
        referral.originalNotes = draft.clinicalNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        referral.interventions = draft.interventions.trimmingCharacters(in: .whitespacesAndNewlines)
        referral.observations = draft.observations
        referral.requiredResources = draft.requiredResources
        referral.structuredNote = draft.structuredNote
        referral.clinicianConfirmed = draft.structuredNote != nil
        addEvent(&referral, .created, by: me.fullName, facilityId: me.facilityId, at: now)
        addEvent(&referral, .submitted, by: me.fullName, facilityId: me.facilityId, at: now)

        // Notify in reverse so the first facility chosen ends up as the named receiving facility.
        for id in askIds.reversed() {
            try send(&referral, to: id, at: now)
        }
        if askIds.count > 1 {
            referral.askedFacilityIds = askIds
            referral.askedFacilityNames = askIds.map { name(of: $0) }
        }
        referrals.append(referral)

        if let delay = simulatedResponseDelay, !askIds.isEmpty {
            let createdId = referral.id
            let startedIn = generation
            Task { [weak self] in
                try? await Task.sleep(for: delay)
                guard let self, self.generation == startedIn else { return }
                self.simulateAcceptance(of: createdId)
            }
        }
        return finish(referral, .created)
    }

    func accept(id: String, note: String) async throws -> Referral {
        try await decide(id: id, accept: true, reason: nil, note: note)
    }

    func decline(id: String, reason: DeclineReason, note: String) async throws -> Referral {
        guard !note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw AppError(.validation, "A reason is required when declining a referral.")
        }
        return try await decide(id: id, accept: false, reason: reason, note: note)
    }

    private func decide(id: String, accept: Bool, reason: DeclineReason?, note: String) async throws -> Referral {
        await pause()
        guard let me = profile, let index = index(of: id), isVisible(referrals[index], to: me) else {
            throw AppError(.notFound)
        }
        var referral = referrals[index]
        let asked = referral.askedFacilityIds?.contains(me.facilityId) ?? false
        guard (asked || me.facilityId == referral.receivingFacilityId), me.canDecide else {
            throw AppError(.forbidden, "Only authorised clinicians at the receiving facility can accept or decline.")
        }
        let mine = view(referral, for: me)
        guard mine.status == .awaitingResponse, !mine.acceptedElsewhere,
              !asked || stillDeciding(referral).contains(me.facilityId) else {
            throw AppError(.conflict, "This referral is no longer awaiting a response.")
        }

        let now = Date()
        let trimmedNote = note.trimmingCharacters(in: .whitespacesAndNewlines)
        sequence += 1
        referral.decisions.append(ReferralDecision(
            id: "demo-dec-\(sequence)", facilityId: me.facilityId, facilityName: me.facility.name,
            accepted: accept, declineReason: reason, notes: trimmedNote, at: now))
        addEvent(&referral, accept ? .accepted : .declined, by: me.fullName, facilityId: me.facilityId,
                 notes: trimmedNote, at: now)

        let others = stillDeciding(referral, except: me.facilityId)
        if !accept && !others.isEmpty {
            // One of several asked facilities declined: the referral stays open for the rest.
            referral.declinedByFacilityIds.append(me.facilityId)
            if me.facilityId == referral.receivingFacilityId {
                referral.receivingFacilityId = others[0]
                referral.receivingFacilityName = name(of: others[0])
            }
        } else {
            referral.status = accept ? .accepted : .declined
            referral.receivingFacilityId = me.facilityId
            referral.receivingFacilityName = me.facility.name
            if accept {
                releaseOthers(&referral, at: now)
            } else if referral.askedFacilityIds == nil && referral.declinedFacilityIds.count >= 2 {
                referral.status = .escalated
                referral.isEscalated = true
                addEvent(&referral, .escalated, notes: "Escalated automatically: declined by more than one facility.",
                         at: now)
            }
        }
        referral.updatedAt = now
        referrals[index] = referral
        return finish(referral, .updated)
    }

    func updateStatus(id: String, to status: ReferralStatus, note: String?) async throws -> Referral {
        await pause()
        guard let me = profile, let index = index(of: id), isVisible(referrals[index], to: me) else {
            throw AppError(.notFound)
        }
        var referral = referrals[index]
        let current = referral.status
        let referringSide = me.facilityId == referral.referringFacilityId
        let receivingSide = me.facilityId == referral.receivingFacilityId
        let allowedFrom: Bool
        let allowedSide: Bool
        let eventType: ReferralEventType
        switch status {
        case .transferred:
            (allowedFrom, allowedSide, eventType) = (current == .accepted, referringSide, .transferred)
        case .inTransit:
            (allowedFrom, allowedSide, eventType) = (current == .transferred, referringSide, .inTransit)
        case .arrived:
            (allowedFrom, allowedSide, eventType) =
                (current == .transferred || current == .inTransit, receivingSide, .arrived)
        case .completed:
            (allowedFrom, allowedSide, eventType) = (current == .arrived, receivingSide, .completed)
        default:
            throw AppError(.validation, "That status cannot be set here.")
        }
        guard allowedSide else { throw AppError(.forbidden, "Your facility cannot make this update.") }
        guard allowedFrom else {
            throw AppError(.conflict, "This referral is \(current.label.lowercased()) and cannot move to \(status.label.lowercased()).")
        }
        let now = Date()
        referral.status = status
        referral.updatedAt = now
        addEvent(&referral, eventType, by: me.fullName, facilityId: me.facilityId, notes: note, at: now)
        referrals[index] = referral
        return finish(referral, .updated)
    }

    func escalate(id: String, reason: EscalationReason, note: String?) async throws -> Referral {
        await pause()
        guard let me = profile, let index = index(of: id), isVisible(referrals[index], to: me) else {
            throw AppError(.notFound)
        }
        var referral = referrals[index]
        guard me.facilityId == referral.referringFacilityId else {
            throw AppError(.forbidden, "Only the referring facility can escalate this referral.")
        }
        guard [.submitted, .awaitingResponse, .declined].contains(referral.status) else {
            throw AppError(.conflict, "This referral is \(referral.status.label.lowercased()) and cannot be escalated.")
        }
        let now = Date()
        referral.status = .escalated
        referral.isEscalated = true
        referral.updatedAt = now
        let detail = [reason.label, note ?? ""].filter { !$0.isEmpty }.joined(separator: ". ")
        addEvent(&referral, .escalated, by: me.fullName, facilityId: me.facilityId, notes: detail, at: now)
        referrals[index] = referral
        return finish(referral, .updated)
    }

    func reroute(id: String, to facilityId: String) async throws -> Referral {
        await pause()
        guard let me = profile, let index = index(of: id), isVisible(referrals[index], to: me) else {
            throw AppError(.notFound)
        }
        var referral = referrals[index]
        guard me.facilityId == referral.referringFacilityId else {
            throw AppError(.forbidden, "Only the referring facility can send this referral elsewhere.")
        }
        guard referral.status == .declined || referral.status == .escalated else {
            throw AppError(.conflict, "This referral is \(referral.status.label.lowercased()) and cannot be sent to another facility.")
        }
        let now = Date()
        try send(&referral, to: facilityId, at: now)
        referral.askedFacilityIds = nil
        referral.askedFacilityNames = nil
        referral.declinedByFacilityIds = []
        referral.releasedFacilityNames = nil
        referral.updatedAt = now
        referrals[index] = referral
        return finish(referral, .updated)
    }

    // MARK: - Notes and capture

    func structureNotes(_ notes: String) async throws -> StructuredNote {
        await pause()
        return DemoNoteStructurer.structure(notes)
    }

    func extractReferral(fromSpeech transcript: String) async throws -> ExtractedReferral {
        await pause()
        return DemoReferralExtractor.fromSpeech(transcript)
    }

    func extractReferral(fromScannedText text: String) async throws -> ExtractedReferral {
        await pause()
        return DemoReferralExtractor.fromScan(text)
    }

    // MARK: - Asking several facilities

    /// Asked facilities that have not declined yet.
    private func stillDeciding(_ referral: Referral, except: String? = nil) -> [String] {
        (referral.askedFacilityIds ?? []).filter { !referral.declinedByFacilityIds.contains($0) && $0 != except }
    }

    private func releaseOthers(_ referral: inout Referral, at now: Date) {
        let names = stillDeciding(referral, except: referral.receivingFacilityId).map { name(of: $0) }
        guard !names.isEmpty else { return }
        referral.releasedFacilityNames = names
        addEvent(&referral, .released, notes: names.joined(separator: ", "), at: now)
    }

    /// Stands in for a clinician at another facility accepting. The county hospital never
    /// answers by itself, because it is where the demo's receiving doctor works: that
    /// answer is given by hand after switching to the doctor.
    func simulateAcceptance(of referralId: String) {
        guard let index = index(of: referralId), referrals[index].status == .awaitingResponse else { return }
        var referral = referrals[index]
        var candidates = referral.askedFacilityIds != nil
            ? stillDeciding(referral)
            : [referral.receivingFacilityId].compactMap { $0 }
        candidates.removeAll { $0 == Self.countyHospitalId }
        guard let responderId = candidates.first, facilities[responderId] != nil else { return }

        let now = Date()
        let note = "Accepted. Bring the patient straight to the maternity unit; we are getting ready."
        sequence += 1
        referral.decisions.append(ReferralDecision(
            id: "demo-dec-\(sequence)", facilityId: responderId, facilityName: name(of: responderId),
            accepted: true, declineReason: nil, notes: note, at: now))
        referral.status = .accepted
        referral.receivingFacilityId = responderId
        referral.receivingFacilityName = name(of: responderId)
        referral.updatedAt = now
        addEvent(&referral, .accepted, by: "Sample Duty Clinician", facilityId: responderId, notes: note, at: now)
        releaseOthers(&referral, at: now)
        referrals[index] = referral
        if let me = profile {
            onReferralChange?(ReferralChange(kind: .updated, referral: view(referral, for: me), local: false))
        }
    }

    /// The referral as one facility sees it. A facility that was asked alongside others sees
    /// itself as the receiving facility while it is still deciding, sees its own decline, and
    /// is told when another facility accepted first.
    private func view(_ stored: Referral, for viewer: Profile) -> Referral {
        var out = stored
        let mine = viewer.facilityId
        guard let asked = stored.askedFacilityIds, asked.contains(mine) else { return out }
        if stored.declinedByFacilityIds.contains(mine) {
            out.status = .declined
            out.receivingFacilityId = mine
            out.receivingFacilityName = name(of: mine)
        } else if stored.status == .awaitingResponse {
            out.receivingFacilityId = mine
            out.receivingFacilityName = name(of: mine)
        } else if mine != stored.receivingFacilityId {
            out.acceptedElsewhere = true
        }
        return out
    }

    // MARK: - Helpers

    private func send(_ referral: inout Referral, to facilityId: String, at now: Date) throws {
        guard let target = facilities[facilityId], target.receivesMaternalEmergencies else {
            throw AppError(.validation, "That facility cannot receive maternal emergency referrals.")
        }
        guard facilityId != referral.referringFacilityId else {
            throw AppError(.validation, "A facility cannot refer to itself.")
        }
        referral.receivingFacilityId = facilityId
        referral.receivingFacilityName = target.name
        referral.status = .awaitingResponse
        addEvent(&referral, .facilityNotified, facilityId: facilityId, at: now)
    }

    private func finish(_ referral: Referral, _ kind: ReferralChange.Kind) -> Referral {
        guard let me = profile else { return referral }
        let exported = view(referral, for: me)
        onReferralChange?(ReferralChange(kind: kind, referral: exported, local: true))
        return exported
    }

    private func addEvent(_ referral: inout Referral, _ type: ReferralEventType, by userName: String? = nil,
                          facilityId: String? = nil, notes: String? = nil, at: Date) {
        sequence += 1
        let trimmed = notes?.trimmingCharacters(in: .whitespacesAndNewlines)
        referral.events.append(ReferralEvent(
            id: "demo-evt-\(sequence)", type: type, userName: userName,
            facilityName: facilityId.map { name(of: $0) },
            notes: (trimmed?.isEmpty ?? true) ? nil : trimmed, at: at))
    }

    private func isVisible(_ referral: Referral, to me: Profile) -> Bool {
        me.facilityId == referral.referringFacilityId || me.facilityId == referral.receivingFacilityId
            || (referral.askedFacilityIds?.contains(me.facilityId) ?? false)
    }

    private func index(of id: String) -> Int? {
        referrals.firstIndex { $0.id == id }
    }

    private func stored(_ id: String) throws -> Facility {
        guard let facility = facilities[id] else { throw AppError(.notFound) }
        return facility
    }

    private func name(of facilityId: String) -> String {
        facilities[facilityId]?.name ?? "Unknown facility"
    }

    private func pause() async {
        guard latency > .zero else { return }
        try? await Task.sleep(for: latency)
    }

    // MARK: - Sample data

    private func seed(now: Date) {
        func ago(minutes: Double) -> Date { now.addingTimeInterval(-minutes * 60) }

        var healthCentre = facility(Self.healthCentreId, "Mwangaza Health Centre (sample)", "DEMO-001", level: 3,
                                    subCounty: "Mashariki", phone: "+254700000101", initiates: true, receives: false)
        healthCentre.verifiedCapabilities = [.bemonc, .maternity]
        healthCentre.readiness[.maternityBeds] = cell(.available, ago(minutes: 180), "Sample Nurse")
        add(healthCentre)

        var county = facility(Self.countyHospitalId, "Bonde County Referral Hospital (sample)", "DEMO-002", level: 5,
                              subCounty: "Kati", phone: "+254700000102", initiates: true, receives: true)
        county.verifiedCapabilities = [.cemonc, .bemonc, .bloodTransfusion, .operatingTheatre, .anaesthesia,
                                       .obstetricServices, .maternity, .criticalCare, .neonatalCare, .laboratory]
        for resource in ReadinessResource.allCases {
            county.readiness[resource] = cell(.available, ago(minutes: 40), "Sample Obstetrician")
        }
        county.readiness[.criticalCare] = cell(.limited, ago(minutes: 40), "Sample Obstetrician")
        add(county)

        var maternity = facility(Self.maternityId, "Tumaini Maternity Hospital (sample)", "DEMO-003", level: 4,
                                 subCounty: "Magharibi", phone: "+254700000103", initiates: false, receives: true)
        maternity.verifiedCapabilities = [.cemonc, .bloodTransfusion, .operatingTheatre, .anaesthesia,
                                          .obstetricServices, .maternity, .neonatalCare]
        for resource in [ReadinessResource.operatingTheatre, .anaesthesia, .obstetricStaff, .neonatalSupport] {
            maternity.readiness[resource] = cell(.available, ago(minutes: 120), "Sample Matron")
        }
        maternity.readiness[.maternityBeds] = cell(.limited, ago(minutes: 120), "Sample Matron")
        // Deliberately old: shows that a stale report counts as unknown.
        maternity.readiness[.bloodTransfusion] = cell(.available, ago(minutes: 26 * 60), "Sample Matron")
        add(maternity)

        var subCounty = facility(Self.subCountyId, "Kusini Sub-County Hospital (sample)", "DEMO-004", level: 4,
                                 subCounty: "Kusini", phone: "+254700000104", initiates: true, receives: true)
        subCounty.verifiedCapabilities = [.bemonc, .obstetricServices, .maternity, .operatingTheatre,
                                          .anaesthesia, .laboratory]
        subCounty.readiness[.operatingTheatre] = cell(.unavailable, ago(minutes: 40), "Sample Clinician")
        subCounty.readiness[.anaesthesia] = cell(.unavailable, ago(minutes: 40), "Sample Clinician")
        subCounty.readiness[.obstetricStaff] = cell(.available, ago(minutes: 40), "Sample Clinician")
        subCounty.readiness[.maternityBeds] = cell(.available, ago(minutes: 40), "Sample Clinician")
        add(subCounty)

        // Waiting on the county hospital: the doctor's "needs response" example.
        var waiting = sample(
            "MHC-2026-0412", .pph, at: ago(minutes: 9),
            notes: "Delivered 40 min ago. Heavy bleeding, estimated 900 ml. Uterus not well contracted. BP 88/52, pulse 128.",
            interventions: "Oxytocin 10 IU IM given. IV fluids running. Uterine massage ongoing.",
            ClinicalObservations(age: 27, pregnancyStatus: .postpartum, gravida: 3, parity: 3, urgency: .critical,
                                 bpSystolic: 88, bpDiastolic: 52, pulse: 128),
            needs: [.bloodTransfusion, .operatingTheatre, .obstetricServices])
        notify(&waiting, Self.countyHospitalId, at: ago(minutes: 9))
        referrals.append(waiting)

        // Declined: the nurse's "find another facility" example.
        var declined = sample(
            "MHC-2026-0409", .eclampsia, at: ago(minutes: 50),
            notes: "36 weeks. Severe headache and blurred vision since morning. BP 172/114. One convulsion at 10:20.",
            interventions: "Magnesium sulphate loading dose given at 10:30.",
            ClinicalObservations(age: 19, pregnancyStatus: .antenatal, gestationWeeks: 36, gravida: 1, parity: 0,
                                 urgency: .critical, bpSystolic: 172, bpDiastolic: 114, pulse: 104),
            needs: [.obstetricServices, .criticalCare])
        notify(&declined, Self.maternityId, at: ago(minutes: 50))
        decide(&declined, Self.maternityId, accept: false, reason: .serviceUnavailable,
               notes: "No critical care service here. Try the county referral hospital.",
               by: "Sample Matron", at: ago(minutes: 38))
        referrals.append(declined)

        var accepted = sample(
            "MHC-2026-0411", .obstructedLabour, at: ago(minutes: 75),
            notes: "Term. In labour 18 hours, no descent for 3 hours. Fetal heart 164.",
            interventions: "IV fluids started. Catheter inserted.",
            ClinicalObservations(age: 23, pregnancyStatus: .inLabour, gestationWeeks: 39, gravida: 1, parity: 0,
                                 urgency: .urgent, bpSystolic: 118, bpDiastolic: 76, pulse: 96),
            needs: [.operatingTheatre, .anaesthesia, .obstetricServices])
        notify(&accepted, Self.countyHospitalId, at: ago(minutes: 75))
        decide(&accepted, Self.countyHospitalId, accept: true, reason: nil,
               notes: "Theatre team alerted. Bring straight to maternity theatre.",
               by: "Sample Obstetrician", at: ago(minutes: 62))
        referrals.append(accepted)

        var onTheWay = sample(
            "MHC-2026-0410", .aph, at: ago(minutes: 120),
            notes: "32 weeks. Painless bleeding, about 300 ml. Fetal movements felt.",
            interventions: "IV access secured. Left lateral position.",
            ClinicalObservations(age: 31, pregnancyStatus: .antenatal, gestationWeeks: 32, gravida: 4, parity: 3,
                                 urgency: .urgent, bpSystolic: 104, bpDiastolic: 66, pulse: 108),
            needs: [.bloodTransfusion, .operatingTheatre, .obstetricServices])
        notify(&onTheWay, Self.countyHospitalId, at: ago(minutes: 120))
        decide(&onTheWay, Self.countyHospitalId, accept: true, reason: nil,
               notes: "Accepted. Blood being cross-matched.", by: "Sample Obstetrician", at: ago(minutes: 105))
        step(&onTheWay, .transferred, .transferred, by: "Sample Nurse", Self.healthCentreId,
             notes: "Handed to ambulance crew with referral letter.", at: ago(minutes: 55))
        step(&onTheWay, .inTransit, .inTransit, by: "Sample Nurse", Self.healthCentreId, at: ago(minutes: 50))
        referrals.append(onTheWay)

        var done = sample(
            "MHC-2026-0398", .sepsis, at: ago(minutes: 27 * 60),
            notes: "Day 4 after delivery. Fever 39.2, foul lochia, lower abdominal pain.",
            interventions: "First dose of IV antibiotics given.",
            ClinicalObservations(age: 34, pregnancyStatus: .postpartum, gravida: 5, parity: 5, urgency: .urgent,
                                 bpSystolic: 96, bpDiastolic: 60, pulse: 118),
            needs: [.obstetricServices])
        notify(&done, Self.countyHospitalId, at: ago(minutes: 27 * 60))
        decide(&done, Self.countyHospitalId, accept: true, reason: nil, notes: "Accepted.",
               by: "Sample Obstetrician", at: ago(minutes: 26 * 60))
        step(&done, .transferred, .transferred, by: "Sample Nurse", Self.healthCentreId, at: ago(minutes: 25 * 60 + 30))
        step(&done, .arrived, .arrived, by: "Sample Obstetrician", Self.countyHospitalId, at: ago(minutes: 25 * 60))
        step(&done, .completed, .completed, by: "Sample Obstetrician", Self.countyHospitalId,
             notes: "Admitted to maternity ward.", at: ago(minutes: 24 * 60))
        referrals.append(done)
    }

    private func facility(_ id: String, _ name: String, _ code: String, level: Int, subCounty: String,
                          phone: String, initiates: Bool, receives: Bool) -> Facility {
        Facility(id: id, name: name, registrationCode: code, level: level, countyName: "Demo County",
                 subCounty: subCounty, phone: phone, canInitiateReferrals: initiates,
                 canReceiveMaternalEmergencies: receives)
    }

    private func add(_ facility: Facility) {
        facilities[facility.id] = facility
        facilityOrder.append(facility.id)
    }

    private func cell(_ status: ReadinessStatus, _ at: Date, _ by: String) -> ReadinessCell {
        ReadinessCell(status: status, lastUpdated: at, updatedBy: by)
    }

    private func sample(_ patientReference: String, _ type: EmergencyType, at: Date, notes: String,
                        interventions: String, _ observations: ClinicalObservations,
                        needs: [Capability]) -> Referral {
        sequence += 1
        var referral = Referral(
            id: "demo-ref-\(sequence)", reference: String(format: "REF-DEMO-%03d", sequence),
            patientReference: patientReference, emergency: type,
            referringFacilityId: Self.healthCentreId, referringFacilityName: name(of: Self.healthCentreId),
            status: .submitted, submittedAt: at, updatedAt: at)
        referral.originalNotes = notes
        referral.interventions = interventions
        referral.observations = observations
        referral.requiredResources = needs
        addEvent(&referral, .created, by: "Sample Nurse", facilityId: Self.healthCentreId, at: at)
        addEvent(&referral, .submitted, by: "Sample Nurse", facilityId: Self.healthCentreId, at: at)
        return referral
    }

    private func notify(_ referral: inout Referral, _ facilityId: String, at: Date) {
        referral.receivingFacilityId = facilityId
        referral.receivingFacilityName = name(of: facilityId)
        referral.status = .awaitingResponse
        referral.updatedAt = at
        addEvent(&referral, .facilityNotified, facilityId: facilityId, at: at)
    }

    private func decide(_ referral: inout Referral, _ facilityId: String, accept: Bool, reason: DeclineReason?,
                        notes: String, by: String, at: Date) {
        sequence += 1
        referral.decisions.append(ReferralDecision(
            id: "demo-dec-\(sequence)", facilityId: facilityId, facilityName: name(of: facilityId),
            accepted: accept, declineReason: reason, notes: notes, at: at))
        step(&referral, accept ? .accepted : .declined, accept ? .accepted : .declined, by: by, facilityId,
             notes: notes, at: at)
    }

    private func step(_ referral: inout Referral, _ status: ReferralStatus, _ eventType: ReferralEventType,
                      by: String, _ facilityId: String, notes: String? = nil, at: Date) {
        referral.status = status
        referral.updatedAt = at
        addEvent(&referral, eventType, by: by, facilityId: facilityId, notes: notes, at: at)
    }
}
