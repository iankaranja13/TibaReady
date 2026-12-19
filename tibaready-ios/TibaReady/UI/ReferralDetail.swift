import SwiftUI

struct ReferralDetailView: View {
    let referralId: String

    @Environment(AppModel.self) private var app
    @Environment(\.openURL) private var openURL
    @State private var referral: Referral?
    @State private var otherFacility: Facility?
    @State private var failure: String?
    @State private var working = false
    @State private var actionError: String?
    @State private var sheet: DetailSheet?
    @State private var confirming: StatusStep?
    @State private var rerouteStart: NewReferralStart?

    enum DetailSheet: String, Identifiable {
        case accept, decline, escalate
        var id: String { rawValue }
    }

    /// A one-tap status change that is confirmed first.
    struct StatusStep: Identifiable {
        var status: ReferralStatus
        var title: String
        var message: String
        var confirm: String
        var done: String
        var id: String { status.rawValue }
    }

    var body: some View {
        Group {
            if let referral, let profile = app.profile {
                detail(referral, profile)
            } else if let failure {
                StateMessage(symbol: "exclamationmark.triangle", title: "Could not load this referral",
                             message: failure) { Task { await load() } }
            } else {
                ProgressView()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.surface)
        .navigationTitle("Referral")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: app.changeTick) { await load() }
        .sheet(item: $sheet) { which in
            if let referral {
                switch which {
                case .accept:
                    AcceptSheet(referral: referral) { note in
                        await run("Accepted. The referring facility has been told.") {
                            try await app.backend.accept(id: referral.id, note: note)
                        }
                    }
                case .decline:
                    DeclineSheet { reason, note in
                        await run("Declined. The referring facility has been told.") {
                            try await app.backend.decline(id: referral.id, reason: reason, note: note)
                        }
                    }
                case .escalate:
                    EscalateSheet { reason in
                        await run("Escalated to the county coordinator") {
                            try await app.backend.escalate(id: referral.id, reason: reason, note: nil)
                        }
                    }
                }
            }
        }
        .alert(confirming?.title ?? "", isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } }),
               presenting: confirming) { step in
            Button(step.confirm) {
                Task {
                    await run(step.done) {
                        try await app.backend.updateStatus(id: referralId, to: step.status, note: nil)
                    }
                }
            }
            Button("Not now", role: .cancel) {}
        } message: { step in
            Text(step.message)
        }
        .alert("That did not go through", isPresented: Binding(get: { actionError != nil }, set: { if !$0 { actionError = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(actionError ?? "")
        }
        .fullScreenCover(item: $rerouteStart) { start in
            NewReferralFlow(start: start)
        }
    }

    // MARK: - Layout

    private func detail(_ referral: Referral, _ profile: Profile) -> some View {
        let side = profile.side(of: referral)
        let actions = ReferralPolicy.allowedActions(profile: profile, referral: referral)
        return ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                headline(referral, profile, side)

                Card {
                    HStack(alignment: .top) {
                        Text(referral.emergency.label).font(.title3.bold())
                        Spacer()
                        if let urgency = referral.observations.urgency {
                            Pill(text: urgency.label, tone: urgency.tone)
                        }
                    }
                    Text("Patient ref \(referral.patientReference)").font(.subheadline.weight(.medium))
                    let details = Format.patientDetails(referral.observations)
                    if !details.isEmpty {
                        Text(details).font(.subheadline)
                    }
                    Text("Sent \(Format.ago(referral.submittedAt)) · Reference \(referral.reference)")
                        .font(.footnote)
                        .foregroundStyle(Palette.textMuted)
                }

                SectionTitle("Clinical picture")
                Card {
                    VitalsGrid(observations: referral.observations)
                    if let note = referral.structuredNote {
                        Divider()
                        StructuredNoteView(note: note)
                    }
                    Divider()
                    Text("Referring clinician's own notes").font(.footnote.weight(.semibold))
                        .foregroundStyle(Palette.textMuted)
                    Text(referral.originalNotes.isEmpty ? "No clinical notes were recorded." : referral.originalNotes)
                    if !referral.interventions.isEmpty {
                        Text("Interventions already given").font(.footnote.weight(.semibold))
                            .foregroundStyle(Palette.textMuted)
                            .padding(.top, 4)
                        Text(referral.interventions)
                    }
                }

                SectionTitle("What the patient needs")
                Card {
                    if referral.requiredResources.isEmpty {
                        Text("None specified").foregroundStyle(Palette.textMuted)
                    } else {
                        Text(referral.requiredResources.map(\.label).joined(separator: ", "))
                    }
                    if side == .receiving, referral.status == .awaitingResponse {
                        Divider()
                        Text("What your facility reports right now:").font(.footnote.weight(.semibold))
                            .foregroundStyle(Palette.textMuted)
                        ReadinessLines(resources: resources(for: referral.requiredResources),
                                       readiness: profile.facility.readiness)
                    }
                }

                SectionTitle("Facilities")
                Card {
                    facilityLine("From", referral.referringFacilityName)
                    Divider()
                    if let names = referral.askedFacilityNames, referral.isAwaitingSeveral, side == .referring {
                        facilityLine("To", names.joined(separator: "\n"))
                        Text("Asked together. The first to accept takes the patient.")
                            .font(.footnote)
                            .foregroundStyle(Palette.textMuted)
                    } else {
                        facilityLine("To", referral.receivingFacilityName ?? "No receiving facility chosen")
                    }
                    if let other = otherFacility, let phone = other.phone, !referral.acceptedElsewhere {
                        Button {
                            if let url = URL(string: "tel:\(phone.replacingOccurrences(of: " ", with: ""))") {
                                openURL(url)
                            }
                        } label: {
                            Label("Call \(other.name)", systemImage: "phone.fill")
                        }
                        .buttonStyle(SecondaryButtonStyle())
                        .padding(.top, 4)
                    }
                }

                SectionTitle("What has happened")
                Card {
                    ForEach(referral.events.sorted { $0.at > $1.at }) { event in
                        TimelineRow(event: event)
                    }
                }
            }
            .padding(16)
        }
        .safeAreaInset(edge: .bottom) {
            if !actions.isEmpty {
                actionBar(actions, referral)
            }
        }
    }

    private func facilityLine(_ label: String, _ name: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(label).font(.footnote.weight(.semibold)).foregroundStyle(Palette.textMuted)
                .frame(width: 44, alignment: .leading)
            Text(name).font(.subheadline.weight(.medium))
        }
    }

    private func actionBar(_ actions: Set<ReferralPolicy.Action>, _ referral: Referral) -> some View {
        VStack(spacing: 10) {
            if actions.contains(.accept) {
                Button("Accept referral") { sheet = .accept }
                    .buttonStyle(PrimaryButtonStyle(color: Palette.available))
            }
            if actions.contains(.decline) {
                Button("Decline") { sheet = .decline }
                    .buttonStyle(SecondaryButtonStyle(color: Palette.unavailable))
            }
            if actions.contains(.markTransferred) {
                Button("Mark handed to transport") {
                    confirming = StatusStep(
                        status: .transferred, title: "Patient handed to transport?",
                        message: "Confirm that the patient has been handed over to the ambulance or transport crew.",
                        confirm: "Yes, handed over", done: "Recorded: handed to transport")
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            if actions.contains(.markInTransit) {
                Button("Mark patient on the way") {
                    confirming = StatusStep(
                        status: .inTransit, title: "Patient on the way?",
                        message: "Confirm that the patient has left your facility. The receiving facility will be shown this.",
                        confirm: "Yes, on the way", done: "Recorded: patient on the way")
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            if actions.contains(.markArrived) {
                Button("Patient has arrived") {
                    confirming = StatusStep(
                        status: .arrived, title: "Confirm arrival",
                        message: "Confirm that the patient has reached your facility.",
                        confirm: "Confirm arrival", done: "Arrival recorded. The referring facility has been told.")
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            if actions.contains(.complete) {
                Button("Complete referral") {
                    confirming = StatusStep(
                        status: .completed, title: "Complete this referral?",
                        message: "Confirm that handover is finished and the patient is under your facility's care. This closes the referral.",
                        confirm: "Complete referral", done: "Referral completed")
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            if actions.contains(.reroute) {
                Button("Find another facility") { rerouteStart = .form(.reroute(of: referral)) }
                    .buttonStyle(PrimaryButtonStyle())
            }
            if actions.contains(.escalate) {
                Button("Escalate to county") { sheet = .escalate }
                    .buttonStyle(SecondaryButtonStyle())
            }
        }
        .disabled(working)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(.regularMaterial)
    }

    // MARK: - Headline

    @ViewBuilder
    private func headline(_ referral: Referral, _ profile: Profile, _ side: ReferralSide?) -> some View {
        let text = headlineText(referral, profile, side)
        let tone: Tone = referral.acceptedElsewhere ? .neutral : referral.status.tone
        VStack(alignment: .leading, spacing: 8) {
            Label(text.title, systemImage: referral.acceptedElsewhere ? "minus.circle.fill" : referral.status.symbol)
                .font(.title3.bold())
            if !text.subtitle.isEmpty {
                Text(text.subtitle).font(.subheadline)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .foregroundStyle(tone.content)
        .background(tone.container, in: RoundedRectangle(cornerRadius: 16))
    }

    private func headlineText(_ referral: Referral, _ profile: Profile, _ side: ReferralSide?)
        -> (title: String, subtitle: String) {
        let receiving = side == .receiving
        let to = referral.receivingFacilityName ?? "the receiving facility"
        let waited = Format.waiting(since: referral.submittedAt)
        if referral.acceptedElsewhere {
            return ("No longer needed",
                    "Another facility accepted this patient first. You do not need to prepare for this patient.")
        }
        switch referral.status {
        case .submitted:
            return ("Submitted, no facility yet",
                    "This referral is recorded but has not been sent to a receiving facility.")
        case .awaitingResponse:
            if receiving {
                return profile.canDecide
                    ? ("Needs your response",
                       "\(referral.referringFacilityName) has been waiting \(waited) for an answer. They will not move the patient until you accept.")
                    : ("Awaiting your facility's response",
                       "A doctor, obstetrician, maternity in-charge or referral coordinator at your facility must accept or decline.")
            }
            if referral.isAwaitingSeveral, let names = referral.askedFacilityNames {
                return ("Awaiting response from \(names.count) facilities",
                        "Waiting \(waited). The first to accept takes the patient, and the others are told straight away that they are no longer needed.")
            }
            return ("Awaiting response from \(to)",
                    "Waiting \(waited). They have not agreed to receive this patient yet. If the patient cannot wait, call them.")
        case .accepted:
            var subtitle = receiving
                ? "Your facility has agreed to receive this patient. Mark arrival when the patient reaches you."
                : "They have agreed to receive this patient. Arrange transport, then mark when the patient leaves."
            if let note = referral.latestDecision?.notes, !note.isEmpty, !receiving {
                subtitle += "\n\n“\(note)”"
            }
            if let released = referral.releasedFacilityNames, !released.isEmpty, !receiving {
                subtitle += "\n\nTold they are no longer needed: \(released.joined(separator: ", "))."
            }
            return ("Accepted by \(to)", subtitle)
        case .declined:
            let decision = referral.latestDecision
            let reason = [decision?.declineReason?.label, decision?.notes]
                .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ". ")
            let given = reason.isEmpty ? "No reason was given" : "Reason given: \(reason)"
            return ("Declined by \(to)",
                    receiving ? given : "\(given)\n\nThis patient still needs a receiving facility.")
        case .transferred:
            return ("Handed to transport for \(to)",
                    receiving
                        ? "The referring facility has handed the patient to transport. Mark arrival when the patient reaches you."
                        : "Mark when the patient is on the way.")
        case .inTransit:
            return ("On the way to \(to)",
                    receiving ? "Prepare to receive. Mark arrival when the patient reaches you."
                              : "The receiving facility will mark arrival.")
        case .arrived:
            return ("Arrived at \(to)",
                    receiving ? "Arrival recorded. Complete the referral once handover is done."
                              : "The receiving facility has recorded the patient's arrival.")
        case .completed:
            return ("Referral completed", "Handover at \(to) is complete.")
        case .escalated:
            return ("Escalated to the county coordinator",
                    receiving
                        ? "The referring facility has asked the county referral coordinator for help with this referral."
                        : "The county referral coordinator has been asked to help place this patient. You can still send it to another facility yourself.")
        }
    }

    // MARK: - Data

    private func load() async {
        do {
            let loaded = try await app.backend.referral(id: referralId)
            referral = loaded
            failure = nil
            // The facility on the other side of this referral, for the call button.
            let mine = app.profile?.facilityId
            let otherId = mine == loaded.referringFacilityId ? loaded.receivingFacilityId : loaded.referringFacilityId
            if let otherId {
                otherFacility = try? await app.backend.facility(id: otherId)
            }
        } catch {
            if referral == nil { failure = AppError.message(for: error) }
        }
    }

    private func run(_ done: String, _ action: @escaping () async throws -> Referral) async {
        working = true
        defer { working = false }
        do {
            referral = try await action()
            sheet = nil
            app.toast = done
        } catch {
            sheet = nil
            actionError = AppError.message(for: error)
            await load()
        }
    }
}

func resources(for capabilities: [Capability]) -> [ReadinessResource] {
    var result: [ReadinessResource] = []
    for capability in capabilities {
        if let resource = capability.resource, !result.contains(resource) {
            result.append(resource)
        }
    }
    return result
}

struct VitalsGrid: View {
    var observations: ClinicalObservations

    var body: some View {
        if observations.hasVitals {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 92), alignment: .leading)], alignment: .leading, spacing: 12) {
                if let systolic = observations.bpSystolic, let diastolic = observations.bpDiastolic {
                    vital("BP mmHg", "\(systolic)/\(diastolic)")
                }
                if let pulse = observations.pulse { vital("Pulse", "\(pulse)") }
                if let rate = observations.respRate { vital("Resp rate", "\(rate)") }
                if let temp = observations.temperature { vital("Temp", "\(Format.temperature(temp)) °C") }
                if let spo2 = observations.spo2 { vital("SpO₂", "\(spo2)%") }
            }
        } else {
            Text("No vital signs recorded").foregroundStyle(Palette.textMuted)
        }
    }

    private func vital(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.caption).foregroundStyle(Palette.textMuted)
            Text(value).font(.title3.weight(.semibold))
        }
    }
}

struct StructuredNoteView: View {
    var note: StructuredNote

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(note.isDemo ? "Sample summary · made by demo rules, not AI"
                              : "Summary drafted by AI from the clinician's notes",
                  systemImage: "text.badge.checkmark")
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Palette.textMuted)
            part("Situation", note.situation)
            part("Background", note.background)
            part("Observations", note.observations)
            if !note.missingFields.isEmpty {
                part("Not stated in the notes", note.missingFields.joined(separator: ", "))
            }
        }
    }

    @ViewBuilder
    private func part(_ title: String, _ text: String?) -> some View {
        if let text, !text.isEmpty {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.caption.weight(.semibold)).foregroundStyle(Palette.textMuted)
                Text(text).font(.subheadline)
            }
        }
    }
}

struct ReadinessLines: View {
    var resources: [ReadinessResource]
    var readiness: [ReadinessResource: ReadinessCell]

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(resources) { resource in
                let cell = readiness[resource]
                let status = cell?.effective() ?? .unknown
                HStack(spacing: 6) {
                    Text("\(resource.label):").font(.subheadline)
                    Text(status.label).font(.subheadline.bold()).foregroundStyle(status.color)
                    if cell?.isStale() == true {
                        Text("(old report)").font(.footnote).foregroundStyle(Palette.textMuted)
                    }
                }
            }
        }
    }
}

struct TimelineRow: View {
    var event: ReferralEvent

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Circle().fill(Palette.brand).frame(width: 8, height: 8).padding(.top, 6)
            VStack(alignment: .leading, spacing: 2) {
                Text(event.type.label).font(.subheadline.weight(.semibold))
                let who = [event.userName, event.facilityName].compactMap { $0 }.joined(separator: " · ")
                if !who.isEmpty {
                    Text(who).font(.footnote).foregroundStyle(Palette.textMuted)
                }
                if let notes = event.notes {
                    Text(event.type == .released ? notes : "“\(notes)”").font(.footnote)
                }
                Text(Format.ago(event.at)).font(.caption).foregroundStyle(Palette.textMuted)
            }
        }
        .padding(.vertical, 2)
    }
}

// MARK: - Sheets

struct AcceptSheet: View {
    var referral: Referral
    var onAccept: (String) async -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var note = ""
    @State private var working = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Card(background: Palette.cardMuted) {
                        Text("\(referral.emergency.label) · \(referral.observations.urgency?.label ?? "")")
                            .font(.headline)
                        Text(Format.patientDetails(referral.observations)).font(.subheadline)
                        Text(Format.vitals(referral.observations)).font(.subheadline)
                    }
                    Text("Accepting tells \(referral.referringFacilityName) that your facility will receive this patient. They will send the patient on your word.")
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Instructions for the referring team (optional)").font(.subheadline.weight(.semibold))
                        TextField("For example: where to bring the patient", text: $note, axis: .vertical)
                            .lineLimit(3...6)
                            .textFieldStyle(.roundedBorder)
                    }
                }
                .padding(16)
            }
            .safeAreaInset(edge: .bottom) {
                Button {
                    working = true
                    Task {
                        await onAccept(note)
                        working = false
                    }
                } label: {
                    if working { ProgressView().tint(.white) } else { Text("Accept referral") }
                }
                .buttonStyle(PrimaryButtonStyle(color: Palette.available))
                .accessibilityIdentifier("confirm-accept")
                .disabled(working)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(.regularMaterial)
            }
            .navigationTitle("Accept this referral?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Not now") { dismiss() } }
            }
        }
    }
}

struct DeclineSheet: View {
    var onDecline: (DeclineReason, String) async -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var reason: DeclineReason?
    @State private var note = ""
    @State private var problem: String?
    @State private var working = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("The referring facility will look for another hospital straight away. Your reason helps them choose the right one.")
                        .foregroundStyle(Palette.textMuted)
                    VStack(alignment: .leading, spacing: 0) {
                        ForEach(DeclineReason.allCases) { option in
                            Button {
                                reason = option
                            } label: {
                                HStack {
                                    Image(systemName: reason == option ? "largecircle.fill.circle" : "circle")
                                        .foregroundStyle(Palette.brand)
                                    Text(option.label).foregroundStyle(Palette.text)
                                    Spacer()
                                }
                                .padding(.vertical, 10)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Say briefly what the reason is").font(.subheadline.weight(.semibold))
                        TextField("Anything that would help them", text: $note, axis: .vertical)
                            .lineLimit(3...6)
                            .textFieldStyle(.roundedBorder)
                    }
                    if let problem {
                        Text(problem).font(.footnote).foregroundStyle(Palette.error)
                    }
                }
                .padding(16)
            }
            .safeAreaInset(edge: .bottom) {
                    Button {
                        guard let reason else {
                            problem = "Choose a reason."
                            return
                        }
                        guard !note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                            problem = "Say briefly what the reason is."
                            return
                        }
                        working = true
                        Task {
                            await onDecline(reason, note)
                            working = false
                        }
                    } label: {
                        if working { ProgressView().tint(.white) } else { Text("Decline referral") }
                    }
                    .buttonStyle(PrimaryButtonStyle(color: Palette.unavailable))
                    .accessibilityIdentifier("confirm-decline")
                    .disabled(working)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(.regularMaterial)
            }
            .navigationTitle("Decline this referral")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Not now") { dismiss() } }
            }
        }
    }
}

struct EscalateSheet: View {
    var onEscalate: (EscalationReason) async -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var working = false

    var body: some View {
        NavigationStack {
            List(EscalationReason.allCases) { reason in
                Button(reason.label) {
                    working = true
                    Task {
                        await onEscalate(reason)
                        working = false
                    }
                }
                .foregroundStyle(Palette.text)
                .disabled(working)
            }
            .navigationTitle("Why are you escalating?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Not now") { dismiss() } }
            }
        }
        .presentationDetents([.medium])
    }
}
