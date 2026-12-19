import Foundation
import Observation
import UserNotifications

enum AppTab: Hashable {
    case new, referrals, facilities, readiness, profile
}

/// App-wide state: who is signed in, which tab is showing, and a counter the screens watch
/// to know when referral or readiness data has changed and should be loaded again.
@MainActor
@Observable
final class AppModel {
    let backend: any Backend
    private let demoBackend: DemoBackend?

    var profile: Profile?
    var demoUser: DemoUser?
    var isSigningIn = false
    var selectedTab: AppTab = .referrals
    /// The referral screens pushed on the Referrals tab, by referral id.
    var referralPath: [String] = []
    /// Goes up whenever a referral or readiness report changes anywhere.
    private(set) var changeTick = 0
    /// How many referrals are waiting for this facility to accept or decline.
    var waitingForAnswer = 0
    /// A short confirmation shown at the bottom of the screen, then cleared.
    var toast: String?

    private let alerts = ReferralAlerts()

    init() {
        let demo = DemoBackend()
        backend = demo
        demoBackend = demo
        wire()
    }

    init(backend: any Backend) {
        self.backend = backend
        demoBackend = backend as? DemoBackend
        wire()
    }

    private func wire() {
        backend.onReferralChange = { [weak self] change in
            self?.referralChanged(change)
        }
        backend.onReadinessChange = { [weak self] in
            self?.changeTick += 1
        }
        alerts.onOpen = { [weak self] referralId in
            self?.open(referralId: referralId)
        }
    }

    var isDemo: Bool { backend.isDemo }

    func signIn(as user: DemoUser) async {
        isSigningIn = true
        defer { isSigningIn = false }
        do {
            let signedIn = try await backend.signIn(as: user)
            referralPath = []
            waitingForAnswer = 0
            profile = signedIn
            demoUser = user
            selectedTab = signedIn.canInitiate && !signedIn.canReceive ? .new : .referrals
            changeTick += 1
            alerts.requestPermission()
        } catch {
            toast = AppError.message(for: error)
        }
    }

    func signOut() {
        backend.signOut()
        profile = nil
        demoUser = nil
        referralPath = []
    }

    /// In demo mode, one phone plays both facilities: switch between the nurse and the doctor.
    func switchDemoUser() async {
        guard let current = demoUser else { return }
        await signIn(as: current == .referringNurse ? .receivingDoctor : .referringNurse)
    }

    func resetDemoData() {
        demoBackend?.reset()
        referralPath = []
        if let refreshed = demoBackend?.profile {
            profile = refreshed
        }
        changeTick += 1
        toast = "Sample data reset"
    }

    func refreshProfile() async {
        if let refreshed = try? await backend.refreshProfile() {
            profile = refreshed
        }
    }

    func open(referralId: String) {
        guard profile != nil else { return }
        selectedTab = .referrals
        referralPath = [referralId]
    }

    private func referralChanged(_ change: ReferralChange) {
        changeTick += 1
        guard !change.local, let profile else { return }
        alerts.post(for: change.referral, viewer: profile)
    }
}

/// Phone notifications for changes made by another facility, such as an acceptance.
/// In this demo build they are local notifications raised while the app is running.
@MainActor
final class ReferralAlerts: NSObject, UNUserNotificationCenterDelegate {
    var onOpen: ((String) -> Void)?

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    func requestPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    func post(for referral: Referral, viewer: Profile) {
        guard let title = Self.title(for: referral, viewer: viewer) else { return }
        let content = UNMutableNotificationContent()
        content.title = title
        // No patient details beyond the emergency type and the referral's own reference.
        content.body = "\(referral.emergency.label) · \(referral.reference)"
        content.sound = .default
        content.userInfo = ["referralId": referral.id]
        let request = UNNotificationRequest(identifier: referral.id, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }

    static func title(for referral: Referral, viewer: Profile) -> String? {
        if referral.acceptedElsewhere {
            return "No longer needed: accepted elsewhere"
        }
        switch (viewer.side(of: referral), referral.status) {
        case (.receiving, .awaitingResponse): return "New referral request"
        case (.receiving, .transferred), (.receiving, .inTransit): return "Patient is on the way"
        case (.referring, .accepted):
            return referral.receivingFacilityName.map { "Accepted by \($0)" } ?? "Referral accepted"
        case (.referring, .declined): return "Referral declined"
        case (.referring, .escalated): return "Referral escalated to county"
        case (.referring, .arrived): return "Patient has arrived"
        default: return nil
        }
    }

    // Show the banner even though the app is open: in the demo it always is.
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            willPresent notification: UNNotification) async
        -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            didReceive response: UNNotificationResponse) async {
        guard let referralId = response.notification.request.content.userInfo["referralId"] as? String else {
            return
        }
        await MainActor.run { onOpen?(referralId) }
    }
}
