import SwiftUI

@main
struct TibaReadyApp: App {
    @State private var app = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
                .tint(Palette.brand)
                // The status colours are tuned for a light background.
                .preferredColorScheme(.light)
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        Group {
            if app.profile == nil {
                EntryView()
            } else {
                MainView()
            }
        }
        .overlay(alignment: .bottom) {
            if let toast = app.toast {
                Text(toast)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(Color(hex: 0x2B3230), in: Capsule())
                    .padding(.bottom, 70)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .task(id: toast) {
                        try? await Task.sleep(for: .seconds(3))
                        app.toast = nil
                    }
            }
        }
        .animation(.default, value: app.toast)
    }
}

/// The first screen. In this build there is no sign-in: you choose which side to play.
struct EntryView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                VStack(spacing: 12) {
                    Image(systemName: "cross.case.fill")
                        .font(.system(size: 44))
                        .foregroundStyle(.white)
                        .frame(width: 92, height: 92)
                        .background(Palette.brand, in: RoundedRectangle(cornerRadius: 22))
                    Text("TibaReady").font(.largeTitle.bold())
                    Text("Maternal emergency referrals, confirmed before the patient moves.")
                        .font(.body)
                        .foregroundStyle(Palette.textMuted)
                        .multilineTextAlignment(.center)
                }
                .padding(.top, 48)

                Card(background: Palette.cardMuted) {
                    Text("Demo mode").font(.headline)
                    Text("This build is not connected to a server. Explore with sample facilities and patients. Nothing is saved or sent.")
                        .font(.subheadline)
                        .foregroundStyle(Palette.textMuted)
                }

                VStack(spacing: 12) {
                    Button {
                        Task { await app.signIn(as: .referringNurse) }
                    } label: {
                        Label("Enter as a referring nurse", systemImage: "arrow.up.forward.circle.fill")
                    }
                    .buttonStyle(PrimaryButtonStyle())

                    Button {
                        Task { await app.signIn(as: .receivingDoctor) }
                    } label: {
                        Label("Enter as a receiving doctor", systemImage: "arrow.down.forward.circle.fill")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
                .disabled(app.isSigningIn)

                Text("You can switch between the two at any time from the Profile tab.")
                    .font(.footnote)
                    .foregroundStyle(Palette.textMuted)
                    .multilineTextAlignment(.center)
            }
            .padding(24)
        }
        .background(Palette.surface)
    }
}

struct MainView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        VStack(spacing: 0) {
            if app.isDemo {
                Text("Demo mode · sample data, nothing is sent")
                    .font(.caption.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 5)
                    .background(Tone.pending.container)
                    .foregroundStyle(Tone.pending.content)
            }
            TabView(selection: $app.selectedTab) {
                if app.profile?.canInitiate == true {
                    CaptureHomeView()
                        .tabItem { Label("New", systemImage: "plus.circle.fill") }
                        .tag(AppTab.new)
                }
                ReferralListView()
                    .tabItem { Label("Referrals", systemImage: "list.bullet.rectangle") }
                    .tag(AppTab.referrals)
                    .badge(app.waitingForAnswer)
                FacilityDirectoryView()
                    .tabItem { Label("Facilities", systemImage: "building.2") }
                    .tag(AppTab.facilities)
                if app.profile?.canReceive == true {
                    ReadinessView()
                        .tabItem { Label("Readiness", systemImage: "checklist") }
                        .tag(AppTab.readiness)
                }
                ProfileView()
                    .tabItem { Label("Profile", systemImage: "person.crop.circle") }
                    .tag(AppTab.profile)
            }
        }
    }
}

/// The New tab: three ways to start a referral.
struct CaptureHomeView: View {
    @Environment(AppModel.self) private var app
    @State private var start: NewReferralStart?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    if let profile = app.profile {
                        Text("\(profile.fullName) · \(profile.facility.name)")
                            .font(.subheadline)
                            .foregroundStyle(Palette.textMuted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    startButton("Speak", "Say it. The form fills in.", "mic.fill", filled: true) { start = .speak }
                    startButton("Scan", "Photograph a written note.", "doc.viewfinder", filled: false) { start = .scan }
                    startButton("Enter", "Fill in the form yourself.", "square.and.pencil", filled: false) {
                        start = .form(ReferralDraft())
                    }
                }
                .padding(16)
            }
            .background(Palette.surface)
            .navigationTitle("New referral")
        }
        .fullScreenCover(item: $start) { start in
            NewReferralFlow(start: start)
        }
    }

    private func startButton(_ title: String, _ hint: String, _ symbol: String, filled: Bool,
                             action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: symbol)
                    .font(.system(size: 30))
                    .frame(width: 56)
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.title2.bold())
                    Text(hint).font(.subheadline).opacity(0.85)
                }
                Spacer()
                Image(systemName: "chevron.right").opacity(0.6)
            }
            .padding(20)
            .frame(maxWidth: .infinity, minHeight: 104)
            .foregroundStyle(filled ? .white : Palette.onBrandContainer)
            .background(filled ? Palette.brand : Palette.brandContainer, in: RoundedRectangle(cornerRadius: 20))
        }
        .buttonStyle(.plain)
    }
}

struct ProfileView: View {
    @Environment(AppModel.self) private var app
    @State private var confirmingSignOut = false
    @State private var confirmingReset = false

    var body: some View {
        NavigationStack {
            ScrollView {
                if let profile = app.profile {
                    VStack(alignment: .leading, spacing: 16) {
                        Card {
                            Text(profile.fullName).font(.title3.bold())
                            Text(profile.designation).foregroundStyle(Palette.textMuted)
                        }

                        SectionTitle("Facility and role")
                        Card {
                            Text(profile.facility.name).font(.headline)
                            Text("\(Format.facilityMeta(profile.facility)) · \(profile.facility.countyName)")
                                .font(.subheadline)
                                .foregroundStyle(Palette.textMuted)
                            Divider()
                            Text(profile.roleLabel).font(.subheadline.weight(.semibold))
                            ForEach(roleLines(profile), id: \.self) { line in
                                Text(line).font(.subheadline).foregroundStyle(Palette.textMuted)
                            }
                        }

                        if app.isDemo {
                            SectionTitle("Demo")
                            Card {
                                Text("One phone plays both facilities. Switch to see the other side of a referral.")
                                    .font(.subheadline)
                                    .foregroundStyle(Palette.textMuted)
                                Button {
                                    Task { await app.switchDemoUser() }
                                } label: {
                                    Label(app.demoUser == .referringNurse
                                          ? "Switch to the receiving doctor"
                                          : "Switch to the referring nurse",
                                          systemImage: "arrow.left.arrow.right")
                                }
                                .buttonStyle(PrimaryButtonStyle())
                                .disabled(app.isSigningIn)
                                Button("Reset sample data") { confirmingReset = true }
                                    .buttonStyle(SecondaryButtonStyle())
                            }
                        }

                        SectionTitle("About")
                        Card {
                            Text("TibaReady coordinates maternal emergency referrals between facilities. It supports clinical judgement and does not replace it. When in doubt, phone the facility.")
                                .font(.subheadline)
                                .foregroundStyle(Palette.textMuted)
                            Text(versionLine).font(.footnote).foregroundStyle(Palette.textMuted)
                        }

                        Button("Sign out", role: .destructive) { confirmingSignOut = true }
                            .frame(maxWidth: .infinity)
                            .padding(.top, 8)
                    }
                    .padding(16)
                }
            }
            .background(Palette.surface)
            .navigationTitle("Profile")
            .alert("Sign out?", isPresented: $confirmingSignOut) {
                Button("Sign out", role: .destructive) { app.signOut() }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("You go back to the first screen. Sample data is kept until you reset it or close the app.")
            }
            .alert("Reset sample data?", isPresented: $confirmingReset) {
                Button("Reset", role: .destructive) { app.resetDemoData() }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Referrals you created and readiness you changed are removed, and the sample referrals come back as they were.")
            }
        }
    }

    private var versionLine: String {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "Version \(version) (\(build))" + (app.isDemo ? " · demo mode" : "")
    }

    private func roleLines(_ profile: Profile) -> [String] {
        var lines: [String] = []
        if profile.canInitiate {
            lines.append("You can start referrals from this facility and follow them until the patient arrives.")
        }
        if profile.canReceive {
            lines.append(profile.canDecide
                ? "You can accept or decline referrals sent to this facility."
                : "You can see referrals sent to this facility. Accepting or declining is for the doctor, obstetrician, maternity in-charge or referral coordinator.")
        }
        if lines.isEmpty {
            lines.append("This facility is not set up to send or receive referrals yet. Ask your county administrator.")
        }
        return lines
    }
}
