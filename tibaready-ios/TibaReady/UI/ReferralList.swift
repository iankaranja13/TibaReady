import SwiftUI

struct ReferralListView: View {
    @Environment(AppModel.self) private var app
    @State private var referrals: [Referral] = []
    @State private var loaded = false
    @State private var failure: String?
    @State private var filter: ReferralFilter = .active

    private var tabs: [ReferralFilter] { ReferralFilter.tabs(for: app.profile) }

    var body: some View {
        @Bindable var app = app
        NavigationStack(path: $app.referralPath) {
            VStack(spacing: 0) {
                Picker("Show", selection: $filter) {
                    ForEach(tabs) { tab in
                        Text(tab.label).tag(tab)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

                content
            }
            .background(Palette.surface)
            .navigationTitle("Referrals")
            .navigationDestination(for: String.self) { id in
                ReferralDetailView(referralId: id)
            }
        }
        .task(id: app.changeTick) { await load() }
        .onChange(of: app.profile?.id, initial: true) {
            // A different user sees different tabs: start on the first one.
            if !tabs.contains(filter) { filter = tabs[0] }
        }
    }

    @ViewBuilder
    private var content: some View {
        let shown = filter.apply(referrals, facilityId: app.profile?.facilityId ?? "")
        if let failure, referrals.isEmpty {
            StateMessage(symbol: "wifi.exclamationmark", title: "Could not load referrals", message: failure) {
                Task { await load() }
            }
            Spacer()
        } else if !loaded {
            ProgressView().padding(40)
            Spacer()
        } else if shown.isEmpty {
            StateMessage(symbol: "tray", title: filter.emptyTitle, message: filter.emptyMessage)
            Spacer()
        } else {
            ScrollView {
                LazyVStack(spacing: 10) {
                    ForEach(shown) { referral in
                        NavigationLink(value: referral.id) {
                            ReferralRow(referral: referral, profile: app.profile)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
            }
            .refreshable { await load() }
        }
    }

    private func load() async {
        do {
            referrals = try await app.backend.listReferrals()
            failure = nil
            // Shown as a badge on the Referrals tab.
            app.waitingForAnswer = ReferralFilter.needsResponse
                .apply(referrals, facilityId: app.profile?.facilityId ?? "").count
        } catch {
            failure = AppError.message(for: error)
        }
        loaded = true
    }
}

struct ReferralRow: View {
    var referral: Referral
    var profile: Profile?

    var body: some View {
        Card {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(referral.emergency.label).font(.headline).foregroundStyle(Palette.text)
                    Text("Patient ref \(referral.patientReference)")
                        .font(.subheadline)
                        .foregroundStyle(Palette.textMuted)
                }
                Spacer()
                if let urgency = referral.observations.urgency {
                    Pill(text: urgency.label, tone: urgency.tone)
                }
            }
            let details = Format.patientDetails(referral.observations)
            if !details.isEmpty {
                Text(details).font(.subheadline).foregroundStyle(Palette.text)
            }
            Text(routeLine).font(.subheadline).foregroundStyle(Palette.textMuted)
            HStack {
                if referral.acceptedElsewhere {
                    Pill(text: "No longer needed", tone: .neutral, symbol: "minus.circle.fill")
                } else {
                    Pill(text: statusLabel, tone: referral.status.tone, symbol: referral.status.symbol)
                }
                Spacer()
                Text(timeLine).font(.footnote).foregroundStyle(Palette.textMuted)
            }
        }
    }

    private var isReceiving: Bool {
        profile.flatMap { $0.side(of: referral) } == .receiving
    }

    private var statusLabel: String {
        referral.status == .awaitingResponse && isReceiving ? "Needs response" : referral.status.label
    }

    private var routeLine: String {
        if isReceiving || referral.acceptedElsewhere {
            return "From \(referral.referringFacilityName)"
        }
        if referral.isAwaitingSeveral, let names = referral.askedFacilityNames {
            return "To \(names.count) facilities · first to accept"
        }
        return referral.receivingFacilityName.map { "To \($0)" } ?? "No receiving facility yet"
    }

    private var timeLine: String {
        referral.status == .awaitingResponse
            ? "Waiting \(Format.waiting(since: referral.submittedAt))"
            : "Sent \(Format.ago(referral.submittedAt))"
    }
}
