import Foundation

/// Which actions a user may take on a referral. The server enforces the same rules;
/// this only decides which buttons are shown.
enum ReferralPolicy {
    enum Action: Hashable {
        case accept, decline, markTransferred, markInTransit, markArrived, complete, escalate, reroute
    }

    static func allowedActions(profile: Profile?, referral: Referral?) -> Set<Action> {
        guard let profile, let referral, !referral.acceptedElsewhere else { return [] }
        switch (profile.side(of: referral), referral.status) {
        case (.receiving, .awaitingResponse):
            return profile.canDecide ? [.accept, .decline] : []
        case (.receiving, .transferred), (.receiving, .inTransit):
            return [.markArrived]
        case (.receiving, .arrived):
            return [.complete]
        case (.referring, .submitted), (.referring, .awaitingResponse):
            return [.escalate]
        case (.referring, .accepted):
            return [.markTransferred]
        case (.referring, .transferred):
            return [.markInTransit]
        case (.referring, .declined):
            return [.reroute, .escalate]
        case (.referring, .escalated):
            return [.reroute]
        default:
            return []
        }
    }
}

/// The tabs of the referral list. Which ones a user sees depends on what their facility does.
enum ReferralFilter: String, Identifiable, Hashable {
    case needsResponse, expected, sent, history, active, closed

    var id: String { rawValue }

    var label: String {
        switch self {
        case .needsResponse: return "To answer"
        case .expected: return "Expected"
        case .sent: return "Sent"
        case .history: return "History"
        case .active: return "Active"
        case .closed: return "Closed"
        }
    }

    var emptyTitle: String {
        switch self {
        case .needsResponse: return "Nothing waiting on you"
        case .expected: return "No patients on the way"
        case .sent, .active: return "No active referrals"
        case .history, .closed: return "Nothing here yet"
        }
    }

    var emptyMessage: String {
        switch self {
        case .needsResponse: return "New referral requests appear here the moment they are sent."
        case .expected: return "Referrals you accept stay here until the patient arrives."
        case .sent, .active: return "Start one from the New tab when a patient needs a higher-level facility."
        case .history, .closed: return "Referrals that are completed, declined or escalated are kept here."
        }
    }

    /// A declined or escalated referral stays in the active list this long, then moves to closed.
    static let unplacedAttentionWindow: TimeInterval = 24 * 60 * 60

    static func tabs(for profile: Profile?) -> [ReferralFilter] {
        guard let profile, profile.canReceive else { return [.active, .closed] }
        return profile.canInitiate
            ? [.needsResponse, .expected, .sent, .history]
            : [.needsResponse, .expected, .history]
    }

    func apply(_ all: [Referral], facilityId: String, now: Date = Date()) -> [Referral] {
        let matching = all.filter { matches($0, facilityId: facilityId, now: now) }
        // The longest-waiting request comes first; everything else is newest first.
        return self == .needsResponse
            ? matching.sorted { $0.submittedAt < $1.submittedAt }
            : matching.sorted { $0.submittedAt > $1.submittedAt }
    }

    func matches(_ referral: Referral, facilityId: String, now: Date) -> Bool {
        let incoming = facilityId == referral.receivingFacilityId && !referral.acceptedElsewhere
        let outgoing = facilityId == referral.referringFacilityId
        switch self {
        case .needsResponse:
            return incoming && referral.status == .awaitingResponse
        case .expected:
            return incoming && referral.status.isPlaced
        case .sent, .active:
            return outgoing && Self.needsAttention(referral, now: now)
        case .history:
            return !ReferralFilter.needsResponse.matches(referral, facilityId: facilityId, now: now)
                && !ReferralFilter.expected.matches(referral, facilityId: facilityId, now: now)
                && !ReferralFilter.sent.matches(referral, facilityId: facilityId, now: now)
        case .closed:
            return !ReferralFilter.active.matches(referral, facilityId: facilityId, now: now)
        }
    }

    private static func needsAttention(_ referral: Referral, now: Date) -> Bool {
        switch referral.status {
        case .completed:
            return false
        case .declined, .escalated:
            return now.timeIntervalSince(referral.updatedAt) < unplacedAttentionWindow
        default:
            return true
        }
    }
}

/// Checks on the new-referral form. Each step is checked before moving to the next.
enum DraftValidator {
    enum Field: Hashable {
        case patientReference, age, pregnancyStatus, gestation, gravida, parity, emergency, urgency
        case bloodPressure, pulse, respRate, temperature, spo2, notes, facility
    }

    static let referenceMaxLength = 50
    static let notesMinLength = 10
    static let notesMaxLength = 4000

    static func validatePatient(_ draft: ReferralDraft) -> [Field: String] {
        var problems: [Field: String] = [:]
        let obs = draft.observations
        let reference = draft.patientReference.trimmingCharacters(in: .whitespacesAndNewlines)
        if reference.isEmpty {
            problems[.patientReference] = "Required"
        } else if reference.count > referenceMaxLength {
            problems[.patientReference] = "Keep the reference under \(referenceMaxLength) characters."
        }
        if let age = obs.age {
            if !(10...60).contains(age) { problems[.age] = "Check the age." }
        } else {
            problems[.age] = "Required"
        }
        if obs.pregnancyStatus == nil { problems[.pregnancyStatus] = "Choose one." }
        if let weeks = obs.gestationWeeks, !(4...45).contains(weeks) {
            problems[.gestation] = "Check the weeks."
        }
        if let gravida = obs.gravida, !(1...20).contains(gravida) {
            problems[.gravida] = "Check this number."
        }
        if let parity = obs.parity {
            if !(0...20).contains(parity) {
                problems[.parity] = "Check this number."
            } else if let gravida = obs.gravida, parity > gravida {
                problems[.parity] = "Parity cannot be more than gravida."
            }
        }
        if draft.emergency == nil { problems[.emergency] = "Choose the type of emergency." }
        if obs.urgency == nil { problems[.urgency] = "Choose one." }
        return problems
    }

    static func validateClinical(_ draft: ReferralDraft) -> [Field: String] {
        var problems: [Field: String] = [:]
        let obs = draft.observations
        switch (obs.bpSystolic, obs.bpDiastolic) {
        case (nil, nil):
            break
        case let (systolic?, diastolic?):
            if !(40...300).contains(systolic) || !(20...200).contains(diastolic) {
                problems[.bloodPressure] = "Check this reading."
            } else if diastolic >= systolic {
                problems[.bloodPressure] = "Enter both numbers, with systolic the higher."
            }
        default:
            problems[.bloodPressure] = "Enter both numbers, with systolic the higher."
        }
        if let pulse = obs.pulse, !(20...250).contains(pulse) { problems[.pulse] = "Check this reading." }
        if let rate = obs.respRate, !(4...80).contains(rate) { problems[.respRate] = "Check this reading." }
        if let temp = obs.temperature, !(30.0...45.0).contains(temp) {
            problems[.temperature] = "Check this reading."
        }
        if let spo2 = obs.spo2, !(50...100).contains(spo2) { problems[.spo2] = "Check this reading." }
        let notes = draft.clinicalNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        if notes.count < notesMinLength {
            problems[.notes] = "Describe the patient's condition in at least a sentence."
        } else if notes.count > notesMaxLength {
            problems[.notes] = "Shorten the notes to 4,000 characters."
        }
        return problems
    }

    static func validateFacility(_ draft: ReferralDraft) -> [Field: String] {
        if draft.receivingFacilityIds.isEmpty && !draft.escalateWithoutFacility {
            return [.facility: "Choose a facility to send this referral to."]
        }
        return [:]
    }
}

/// Turns what was read from speech or a scan into a draft the clinician then checks.
enum DraftPrefill {
    static func draft(from read: ExtractedReferral, source: ReferralDraft.CaptureSource) -> ReferralDraft {
        var draft = ReferralDraft()
        draft.captureSource = source
        draft.captureUnread = read.isEmpty
        draft.observations = read.observations
        if read.observations.pregnancyStatus == .postpartum {
            draft.observations.gestationWeeks = nil
        }
        draft.emergency = read.emergency
        draft.clinicalNotes = read.clinicalNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        if let emergency = read.emergency {
            draft.requiredResources = emergency.typicalNeeds
        }
        return draft
    }
}
