import SwiftUI

/// Every facility that can receive maternal emergencies, with what each reports right now.
struct FacilityDirectoryView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.openURL) private var openURL
    @State private var facilities: [Facility] = []
    @State private var loaded = false
    @State private var failure: String?
    @State private var search = ""

    private var shown: [Facility] {
        let query = search.trimmingCharacters(in: .whitespaces).lowercased()
        guard !query.isEmpty else { return facilities }
        return facilities.filter {
            $0.name.lowercased().contains(query) || $0.subCounty.lowercased().contains(query)
                || $0.countyName.lowercased().contains(query)
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: 12) {
                    if let failure, facilities.isEmpty {
                        StateMessage(symbol: "wifi.exclamationmark", title: "Could not load facilities",
                                     message: failure) { Task { await load() } }
                    } else if !loaded {
                        ProgressView().padding(40)
                    } else if shown.isEmpty {
                        StateMessage(symbol: "magnifyingglass", title: "No facility matches",
                                     message: "Check the spelling, or clear the search to see every facility.")
                    } else {
                        ForEach(shown) { facility in
                            card(facility)
                        }
                    }
                }
                .padding(16)
            }
            .background(Palette.surface)
            .navigationTitle("Facilities")
            .searchable(text: $search, prompt: "Search by name or county")
            .refreshable { await load() }
        }
        .task(id: app.changeTick) { await load() }
    }

    private func card(_ facility: Facility) -> some View {
        Card {
            Text(facility.name).font(.headline)
            Text("\(Format.facilityMeta(facility)) · \(facility.countyName)")
                .font(.subheadline)
                .foregroundStyle(Palette.textMuted)
            Text(facility.verifiedCapabilities.isEmpty
                 ? "No verified services on record."
                 : "Verified services: \(facility.verifiedCapabilities.map(\.label).joined(separator: ", "))")
                .font(.footnote)
                .foregroundStyle(Palette.textMuted)
            Divider()
            ReadinessLines(resources: ReadinessResource.allCases, readiness: facility.readiness)
            if let oldest = facility.readiness.values.compactMap(\.lastUpdated).min() {
                let stale = facility.readiness.values.contains { $0.isStale() }
                Text("Oldest report \(Format.waiting(since: oldest)) ago."
                     + (stale ? " Old reports count as unknown." : ""))
                    .font(.footnote)
                    .foregroundStyle(Palette.textMuted)
            } else {
                Text("No readiness reported").font(.footnote).foregroundStyle(Palette.textMuted)
            }
            if let phone = facility.phone {
                Button {
                    if let url = URL(string: "tel:\(phone)") { openURL(url) }
                } label: {
                    Label("Call facility", systemImage: "phone.fill")
                }
                .buttonStyle(SecondaryButtonStyle())
            }
        }
    }

    private func load() async {
        do {
            facilities = try await app.backend.receivingFacilities()
            failure = nil
        } catch {
            failure = AppError.message(for: error)
        }
        loaded = true
    }
}

/// Where a receiving facility says what it can offer right now.
struct ReadinessView: View {
    @Environment(AppModel.self) private var app
    @State private var entered: [ReadinessResource: ReadinessStatus] = [:]
    @State private var saving = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                if let profile = app.profile {
                    content(profile)
                        .padding(16)
                }
            }
            .background(Palette.surface)
            .navigationTitle("Readiness")
        }
        .onAppear { reset() }
        .onChange(of: app.profile?.facility) { reset() }
    }

    @ViewBuilder
    private func content(_ profile: Profile) -> some View {
        let facility = profile.facility
        let staleCount = facility.readiness.values.filter { $0.isStale() }.count
        VStack(alignment: .leading, spacing: 14) {
            Text(facility.name).font(.headline)
            Text("Say what your facility can offer right now. Referring facilities are matched against this, and a report older than 12 hours is shown to them as unknown.")
                .font(.subheadline)
                .foregroundStyle(Palette.textMuted)
            if staleCount > 0 {
                Notice(text: staleCount == 1
                       ? "1 report is out of date and shown to others as unknown. Confirm or correct it."
                       : "\(staleCount) reports are out of date and shown to others as unknown. Confirm or correct them.")
            }
            if !profile.canUpdateReadiness {
                Notice(text: "You can see your facility's readiness, but your role cannot change it.", tone: .neutral,
                       symbol: "lock")
            }

            ForEach(ReadinessResource.allCases) { resource in
                row(resource, facility.readiness[resource], editable: profile.canUpdateReadiness)
            }

            if profile.canUpdateReadiness {
                if hasChanges(facility) {
                    Text("You have changes that are not saved yet.").font(.footnote).foregroundStyle(Palette.caution)
                }
                if let failure {
                    Text(failure).font(.footnote).foregroundStyle(Palette.error)
                }
                Button {
                    Task { await save() }
                } label: {
                    if saving {
                        ProgressView().tint(.white)
                    } else {
                        Text(hasChanges(facility) ? "Save readiness" : "Confirm still correct")
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(saving || entered.isEmpty)
                Text("Saving re-confirms every line, even ones you did not change.")
                    .font(.footnote)
                    .foregroundStyle(Palette.textMuted)
            }
        }
    }

    private func row(_ resource: ReadinessResource, _ cell: ReadinessCell?, editable: Bool) -> some View {
        Card {
            HStack {
                Text(resource.label).font(.headline)
                Spacer()
                let effective = cell?.effective() ?? .unknown
                Pill(text: effective.label, tone: effective.tone)
            }
            HStack(spacing: 8) {
                ForEach(ReadinessStatus.reportable, id: \.self) { status in
                    let selected = entered[resource] == status
                    Button {
                        entered[resource] = status
                    } label: {
                        Text(status.label)
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 40)
                            .foregroundStyle(selected ? status.tone.content : Palette.text)
                            .background(selected ? status.tone.container : Palette.cardMuted,
                                        in: RoundedRectangle(cornerRadius: 10))
                            .overlay(RoundedRectangle(cornerRadius: 10)
                                .stroke(selected ? status.color : Palette.outline, lineWidth: selected ? 1.5 : 0.5))
                    }
                    .buttonStyle(.plain)
                    .disabled(!editable)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            Text(reportedLine(cell)).font(.footnote).foregroundStyle(Palette.textMuted)
        }
    }

    private func reportedLine(_ cell: ReadinessCell?) -> String {
        guard let cell, let updated = cell.lastUpdated else {
            return "Never reported. Shown to others as unknown."
        }
        let reported = cell.updatedBy.map { "Reported \(Format.ago(updated)) by \($0)" }
            ?? "Reported \(Format.ago(updated))"
        return cell.isStale() ? "\(reported). Too old to rely on: shown to others as unknown." : reported
    }

    private func hasChanges(_ facility: Facility) -> Bool {
        entered.contains { resource, status in facility.readiness[resource]?.status != status }
    }

    private func reset() {
        guard let facility = app.profile?.facility else { return }
        entered = facility.readiness.mapValues(\.status).filter { $0.value != .unknown }
    }

    private func save() async {
        saving = true
        failure = nil
        defer { saving = false }
        do {
            _ = try await app.backend.updateReadiness(entered)
            await app.refreshProfile()
            app.toast = "Readiness saved"
        } catch {
            failure = AppError.message(for: error)
        }
    }
}
