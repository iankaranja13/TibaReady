import Foundation

enum DemoUser: String, CaseIterable, Identifiable {
    case referringNurse, receivingDoctor

    var id: String { rawValue }
}

/// Everything the screens need from a server. `DemoBackend` implements it in memory;
/// a client for the TibaReady REST API can implement the same protocol later.
@MainActor
protocol Backend: AnyObject {
    /// True when data is sample data held on the phone and nothing is sent anywhere.
    var isDemo: Bool { get }
    /// How many facilities one referral may ask at once.
    var maxFacilitiesPerReferral: Int { get }
    /// Called after any referral is created or changed, by this user or another facility.
    var onReferralChange: ((ReferralChange) -> Void)? { get set }
    var onReadinessChange: (() -> Void)? { get set }

    func signIn(as user: DemoUser) async throws -> Profile
    func refreshProfile() async throws -> Profile
    func signOut()

    func listReferrals() async throws -> [Referral]
    func referral(id: String) async throws -> Referral
    func createReferral(_ draft: ReferralDraft) async throws -> Referral
    func accept(id: String, note: String) async throws -> Referral
    func decline(id: String, reason: DeclineReason, note: String) async throws -> Referral
    func updateStatus(id: String, to status: ReferralStatus, note: String?) async throws -> Referral
    func escalate(id: String, reason: EscalationReason, note: String?) async throws -> Referral
    func reroute(id: String, to facilityId: String) async throws -> Referral

    func receivingFacilities() async throws -> [Facility]
    func facility(id: String) async throws -> Facility
    func matchFacilities(needs: [Capability], allowLimited: Bool) async throws -> [FacilityMatch]
    func updateReadiness(_ statuses: [ReadinessResource: ReadinessStatus]) async throws -> Facility

    func structureNotes(_ notes: String) async throws -> StructuredNote
    func extractReferral(fromSpeech transcript: String) async throws -> ExtractedReferral
    func extractReferral(fromScannedText text: String) async throws -> ExtractedReferral
}
