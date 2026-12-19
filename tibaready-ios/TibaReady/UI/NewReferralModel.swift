import Foundation
import Observation

/// How the new-referral screen is opened.
enum NewReferralStart: Identifiable, Hashable {
    case speak
    case scan
    case form(ReferralDraft)

    var id: String {
        switch self {
        case .speak: return "speak"
        case .scan: return "scan"
        case .form(let draft): return "form-\(draft.rerouteReferralId ?? "new")"
        }
    }
}

/// State and rules for the four-step new-referral form.
@MainActor
@Observable
final class NewReferralModel {
    enum Step: Int, CaseIterable {
        case patient, clinical, facility, review

        var title: String {
            switch self {
            case .patient: return "Patient"
            case .clinical: return "Clinical picture"
            case .facility: return "Receiving facility"
            case .review: return "Check and send"
            }
        }
    }

    enum MatchState: Equatable {
        case noNeeds, loading, loaded, failed(String)
    }

    var draft: ReferralDraft
    var step: Step
    var problems: [DraftValidator.Field: String] = [:]

    var matches: [FacilityMatch] = []
    var matchState: MatchState = .noNeeds

    /// A summary that has been drafted but not yet attached by the clinician.
    var pendingSummary: StructuredNote?
    /// The notes text the current summary (pending or attached) was written from.
    private var summarySource: String?
    var structuring = false
    var structureError: String?

    var sending = false
    var sendError: String?

    private let backend: any Backend

    init(draft: ReferralDraft, backend: any Backend) {
        self.draft = draft
        self.backend = backend
        // Sending a referral elsewhere keeps the clinical details and starts at the facility step.
        step = draft.isReroute ? .facility : .patient
        if draft.structuredNote != nil {
            summarySource = draft.clinicalNotes
        }
    }

    var isDemo: Bool { backend.isDemo }
    var firstStep: Step { draft.isReroute ? .facility : .patient }
    var steps: [Step] { Step.allCases.filter { $0.rawValue >= firstStep.rawValue } }
    var maxFacilities: Int { draft.isReroute ? 1 : backend.maxFacilitiesPerReferral }

    /// True once anything has been entered, so leaving asks before discarding.
    var hasContent: Bool {
        draft != ReferralDraft() || pendingSummary != nil
    }

    // MARK: - Moving between steps

    func next() {
        switch step {
        case .patient: problems = DraftValidator.validatePatient(draft)
        case .clinical: problems = DraftValidator.validateClinical(draft)
        case .facility: problems = DraftValidator.validateFacility(draft)
        case .review: problems = [:]
        }
        guard problems.isEmpty, let following = Step(rawValue: step.rawValue + 1) else { return }
        step = following
    }

    func back() {
        guard step != firstStep, let previous = Step(rawValue: step.rawValue - 1) else { return }
        problems = [:]
        step = previous
    }

    // MARK: - Patient step

    func setEmergency(_ type: EmergencyType) {
        draft.emergency = type
        problems[.emergency] = nil
        if !draft.resourcesEdited {
            draft.requiredResources = type.typicalNeeds
        }
    }

    func setPregnancyStatus(_ status: PregnancyStatus) {
        draft.observations.pregnancyStatus = status
        problems[.pregnancyStatus] = nil
        if status == .postpartum {
            draft.observations.gestationWeeks = nil
        }
    }

    // MARK: - Notes summary

    /// The summary no longer matches the notes it was written from, so it must not be sent.
    var summaryIsStale: Bool {
        guard draft.structuredNote != nil || pendingSummary != nil else { return false }
        return summarySource != draft.clinicalNotes
    }

    func structureNotes() async {
        let notes = draft.clinicalNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        guard notes.count >= DraftValidator.notesMinLength else {
            problems[.notes] = "Describe the patient's condition in at least a sentence."
            return
        }
        structuring = true
        structureError = nil
        defer { structuring = false }
        do {
            // Only the notes text is passed on: no patient reference and no facility.
            let note = try await backend.structureNotes(notes)
            draft.structuredNote = nil
            pendingSummary = note
            summarySource = draft.clinicalNotes
        } catch {
            structureError = "A summary could not be prepared. \(AppError.message(for: error)) You can still send the referral with your notes as they are."
        }
    }

    func attachSummary() {
        draft.structuredNote = pendingSummary
        pendingSummary = nil
    }

    func discardSummary() {
        draft.structuredNote = nil
        pendingSummary = nil
        summarySource = nil
    }

    // MARK: - Facility step

    func toggleNeed(_ capability: Capability) {
        draft.resourcesEdited = true
        if let index = draft.requiredResources.firstIndex(of: capability) {
            draft.requiredResources.remove(at: index)
        } else {
            // Keep the needs in a fixed order however they were tapped.
            draft.requiredResources = Capability.allCases.filter {
                draft.requiredResources.contains($0) || $0 == capability
            }
        }
    }

    func loadMatches() async {
        let needs = draft.requiredResources
        guard !needs.isEmpty else {
            matches = []
            matchState = .noNeeds
            clearSelection()
            return
        }
        matchState = .loading
        do {
            var found = try await backend.matchFacilities(needs: needs, allowLimited: draft.allowLimited)
            // The answer may be for needs that have changed since it was asked for.
            guard needs == draft.requiredResources else { return }
            for index in found.indices {
                found[index].declined = draft.declinedFacilityIds.contains(found[index].id)
            }
            matches = found
            matchState = .loaded
            // Drop any chosen facility that is no longer eligible.
            let eligible = Set(found.map(\.id))
            let kept = draft.receivingFacilityIds.filter { eligible.contains($0) }
            if kept != draft.receivingFacilityIds {
                draft.receivingFacilityIds = kept
                draft.receivingFacilityNames = kept.compactMap { id in found.first { $0.id == id }?.facility.name }
            }
        } catch {
            matches = []
            matchState = .failed(AppError.message(for: error))
        }
    }

    func isSelected(_ match: FacilityMatch) -> Bool {
        draft.receivingFacilityIds.contains(match.id)
    }

    func toggleFacility(_ match: FacilityMatch) {
        problems[.facility] = nil
        draft.escalateWithoutFacility = false
        if let index = draft.receivingFacilityIds.firstIndex(of: match.id) {
            draft.receivingFacilityIds.remove(at: index)
            draft.receivingFacilityNames.remove(at: index)
        } else if maxFacilities == 1 {
            draft.receivingFacilityIds = [match.id]
            draft.receivingFacilityNames = [match.facility.name]
        } else if draft.receivingFacilityIds.count < maxFacilities {
            draft.receivingFacilityIds.append(match.id)
            draft.receivingFacilityNames.append(match.facility.name)
        }
    }

    /// Send with no receiving facility and ask the county coordinator to place the patient.
    func chooseEscalation() {
        clearSelection()
        draft.escalateWithoutFacility = true
        problems[.facility] = nil
        step = .review
    }

    var selectedMatches: [FacilityMatch] {
        draft.receivingFacilityIds.compactMap { id in matches.first { $0.id == id } }
    }

    private func clearSelection() {
        draft.receivingFacilityIds = []
        draft.receivingFacilityNames = []
    }

    // MARK: - Sending

    var sendLabel: String {
        if draft.escalateWithoutFacility { return "Send and escalate" }
        let count = draft.receivingFacilityIds.count
        return count > 1 ? "Send to \(count) facilities" : "Send referral"
    }

    /// Sends the referral. Returns the referral to show next, or nil if it did not go through.
    func send() async -> Referral? {
        sending = true
        sendError = nil
        defer { sending = false }
        var outgoing = draft
        if summaryIsStale {
            outgoing.structuredNote = nil
        }
        do {
            if let rerouteId = outgoing.rerouteReferralId {
                guard let target = outgoing.receivingFacilityIds.first else { return nil }
                return try await backend.reroute(id: rerouteId, to: target)
            }
            let created = try await backend.createReferral(outgoing)
            if outgoing.escalateWithoutFacility {
                return try await backend.escalate(id: created.id, reason: .noEligibleFacility, note: nil)
            }
            return created
        } catch {
            sendError = "The referral was not sent. \(AppError.message(for: error))"
            return nil
        }
    }
}
