import Foundation

struct ReadinessCell: Hashable {
    /// A report older than this is shown to everyone as unknown.
    static let freshness: TimeInterval = 12 * 60 * 60

    var status: ReadinessStatus
    var lastUpdated: Date?
    var updatedBy: String?

    func isStale(now: Date = Date()) -> Bool {
        guard let lastUpdated else { return false }
        return now.timeIntervalSince(lastUpdated) > Self.freshness
    }

    /// What other facilities see: a missing or old report counts as unknown, never as available.
    func effective(now: Date = Date()) -> ReadinessStatus {
        guard lastUpdated != nil, !isStale(now: now) else { return .unknown }
        return status
    }
}

struct Facility: Identifiable, Hashable {
    var id: String
    var name: String
    var registrationCode: String
    var level: Int
    var countyName: String
    var subCounty: String
    var phone: String?
    var isActive = true
    var canInitiateReferrals: Bool
    var canReceiveMaternalEmergencies: Bool
    var verifiedCapabilities: [Capability] = []
    var readiness: [ReadinessResource: ReadinessCell] = [:]

    var receivesMaternalEmergencies: Bool { isActive && canReceiveMaternalEmergencies }

    func readiness(of resource: ReadinessResource, now: Date = Date()) -> ReadinessStatus {
        readiness[resource]?.effective(now: now) ?? .unknown
    }
}

/// A facility that passed matching for a set of needs, with the readiness lines that mattered.
struct FacilityMatch: Identifiable, Hashable {
    var facility: Facility
    /// Readiness for each needed resource, in the order the needs were given.
    var relevant: [ReadinessResource]
    var statuses: [ReadinessResource: ReadinessStatus]
    /// Set by the new-referral screen when this facility already declined the referral.
    var declined = false

    var id: String { facility.id }

    var limited: [ReadinessResource] {
        relevant.filter { statuses[$0] == .limited }
    }
}

struct Profile: Hashable {
    static let decisionRoles: Set<String> = [
        "doctor", "on_call_obstetrician", "maternity_in_charge", "facility_referral_coordinator",
    ]

    var id: String
    var fullName: String
    var designation: String
    var role: String
    var facility: Facility
    var canUpdateReadinessPermission = true

    var facilityId: String { facility.id }
    var canDecide: Bool { Self.decisionRoles.contains(role) }
    var canInitiate: Bool { facility.isActive && facility.canInitiateReferrals }
    var canReceive: Bool { facility.receivesMaternalEmergencies }
    var canUpdateReadiness: Bool { canUpdateReadinessPermission && facility.isActive }

    var roleLabel: String {
        switch role {
        case "nurse": return "Nurse"
        case "clinical_officer": return "Clinical officer"
        case "doctor": return "Doctor"
        case "on_call_obstetrician": return "On-call obstetrician"
        case "maternity_in_charge": return "Maternity in-charge"
        case "facility_referral_coordinator": return "Facility referral coordinator"
        default: return "Facility staff"
        }
    }

    func side(of referral: Referral) -> ReferralSide? {
        if facilityId == referral.receivingFacilityId { return .receiving }
        if facilityId == referral.referringFacilityId { return .referring }
        return nil
    }
}

/// Patient details and vital signs. No names: the patient is identified by a reference only.
struct ClinicalObservations: Hashable {
    var age: Int?
    var pregnancyStatus: PregnancyStatus?
    var gestationWeeks: Int?
    var gravida: Int?
    var parity: Int?
    var urgency: Urgency?
    var bpSystolic: Int?
    var bpDiastolic: Int?
    var pulse: Int?
    var respRate: Int?
    var temperature: Double?
    var spo2: Int?

    var hasVitals: Bool {
        (bpSystolic != nil && bpDiastolic != nil) || pulse != nil || respRate != nil
            || temperature != nil || spo2 != nil
    }
}

struct StructuredNote: Hashable {
    var situation: String?
    var background: String?
    var observations: String?
    var missingFields: [String] = []
    var summaryEn: String?
    var summarySw: String?
    /// True when made by on-device rules, not by AI.
    var isDemo = false
}

struct ReferralEvent: Identifiable, Hashable {
    var id: String
    var type: ReferralEventType
    var userName: String?
    var facilityName: String?
    var notes: String?
    var at: Date
}

struct ReferralDecision: Identifiable, Hashable {
    var id: String
    var facilityId: String
    var facilityName: String
    var accepted: Bool
    var declineReason: DeclineReason?
    var notes: String
    var at: Date
}

struct Referral: Identifiable, Hashable {
    var id: String
    var reference: String
    var patientReference: String
    var emergency: EmergencyType
    var referringFacilityId: String
    var referringFacilityName: String
    var receivingFacilityId: String?
    var receivingFacilityName: String?
    var status: ReferralStatus
    var submittedAt: Date
    var updatedAt: Date
    var isEscalated = false
    var requiredResources: [Capability] = []
    var originalNotes = ""
    var interventions = ""
    var observations = ClinicalObservations()
    var structuredNote: StructuredNote?
    var clinicianConfirmed = false
    var events: [ReferralEvent] = []
    var decisions: [ReferralDecision] = []

    // Asking several facilities at once (demo mode only; the server holds one facility).
    var askedFacilityIds: [String]?
    var askedFacilityNames: [String]?
    var declinedByFacilityIds: [String] = []
    var releasedFacilityNames: [String]?
    /// Set for a viewer whose facility was asked but another facility accepted first.
    var acceptedElsewhere = false

    var isAwaitingSeveral: Bool {
        status == .awaitingResponse && (askedFacilityNames?.count ?? 0) > 1
    }

    var latestDecision: ReferralDecision? {
        decisions.max { $0.at < $1.at }
    }

    /// Facilities that have declined this referral, in the order they did.
    var declinedFacilityIds: [String] {
        var ids: [String] = []
        for decision in decisions where !decision.accepted && !ids.contains(decision.facilityId) {
            ids.append(decision.facilityId)
        }
        return ids
    }
}

/// What the clinician is filling in before a referral is sent.
struct ReferralDraft: Hashable {
    enum CaptureSource { case speech, photo }

    var captureSource: CaptureSource?
    /// True when a capture could not be turned into fields and only the text was kept.
    var captureUnread = false

    var patientReference = ""
    var observations = ClinicalObservations()
    var emergency: EmergencyType?
    var clinicalNotes = ""
    var interventions = ""
    var structuredNote: StructuredNote?
    var requiredResources: [Capability] = []
    /// Once the clinician changes the needs, they are no longer reset from the emergency type.
    var resourcesEdited = false
    var receivingFacilityIds: [String] = []
    var receivingFacilityNames: [String] = []
    var escalateWithoutFacility = false
    var allowLimited = true

    var rerouteReferralId: String?
    var rerouteReference: String?
    var declinedFacilityIds: [String] = []

    var isReroute: Bool { rerouteReferralId != nil }

    static func reroute(of referral: Referral) -> ReferralDraft {
        var draft = ReferralDraft()
        draft.patientReference = referral.patientReference
        draft.observations = referral.observations
        draft.emergency = referral.emergency
        draft.clinicalNotes = referral.originalNotes
        draft.interventions = referral.interventions
        draft.structuredNote = referral.structuredNote
        draft.requiredResources = referral.requiredResources
        draft.resourcesEdited = true
        draft.rerouteReferralId = referral.id
        draft.rerouteReference = referral.reference
        draft.declinedFacilityIds = referral.declinedFacilityIds
        return draft
    }
}

/// Fields read out of speech or a scanned note. Everything is optional: only what was found.
struct ExtractedReferral: Hashable {
    var observations = ClinicalObservations()
    var emergency: EmergencyType?
    var clinicalNotes = ""

    /// True when nothing beyond the raw text could be made out.
    var isEmpty: Bool {
        observations == ClinicalObservations() && emergency == nil
    }
}

struct ReferralChange {
    enum Kind { case created, updated }
    var kind: Kind
    var referral: Referral
    /// True when this device's user made the change; false when it came from another facility.
    var local: Bool
}

struct AppError: LocalizedError, Equatable {
    enum Kind { case forbidden, notFound, conflict, validation, unavailable, unknown }

    var kind: Kind
    var detail: String?

    init(_ kind: Kind, _ detail: String? = nil) {
        self.kind = kind
        self.detail = detail
    }

    var message: String {
        if let detail, !detail.isEmpty { return detail }
        switch kind {
        case .forbidden: return "Your account is not allowed to do that."
        case .notFound: return "That referral or facility could not be found. It may have been removed."
        case .conflict: return "This referral changed while you were looking at it. Here is how it stands now."
        case .validation: return "Some details were not accepted. Check them and try again."
        case .unavailable: return "That service is not available right now. Try again shortly."
        case .unknown: return "Something went wrong. Try again."
        }
    }

    var errorDescription: String? { message }

    static func message(for error: Error) -> String {
        (error as? AppError)?.message ?? AppError(.unknown).message
    }
}
