import SwiftUI

/// The full-screen flow for a new referral: an optional Speak or Scan step, then the form.
struct NewReferralFlow: View {
    @State private var stage: NewReferralStart

    init(start: NewReferralStart) {
        _stage = State(initialValue: start)
    }

    var body: some View {
        switch stage {
        case .speak:
            SpeakView { draft in stage = .form(draft) }
        case .scan:
            ScanView { draft in stage = .form(draft) }
        case .form(let draft):
            NewReferralForm(draft: draft)
        }
    }
}

struct NewReferralForm: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var model: NewReferralModel?
    @State private var confirmingDiscard = false
    private let initialDraft: ReferralDraft

    init(draft: ReferralDraft) {
        initialDraft = draft
    }

    var body: some View {
        NavigationStack {
            Group {
                if let model {
                    form(model)
                } else {
                    ProgressView()
                }
            }
            .background(Palette.surface)
            .navigationTitle(initialDraft.isReroute ? "Find another facility" : "New referral")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") {
                        if model?.hasContent == true { confirmingDiscard = true } else { dismiss() }
                    }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Done") { hideKeyboard() }
                }
            }
            .alert("Discard this referral?", isPresented: $confirmingDiscard) {
                Button("Discard", role: .destructive) { dismiss() }
                Button("Keep editing", role: .cancel) {}
            } message: {
                Text(initialDraft.isReroute
                     ? "Nothing will be sent. The patient will still have no receiving facility."
                     : "What you have entered will be lost and nothing will be sent.")
            }
        }
        .onAppear {
            if model == nil {
                model = NewReferralModel(draft: initialDraft, backend: app.backend)
            }
        }
        .interactiveDismissDisabled()
    }

    private func form(_ model: NewReferralModel) -> some View {
        VStack(spacing: 0) {
            let position = (model.steps.firstIndex(of: model.step) ?? 0) + 1
            VStack(alignment: .leading, spacing: 6) {
                Text("Step \(position) of \(model.steps.count) · \(model.step.title)")
                    .font(.subheadline.weight(.semibold))
                ProgressView(value: Double(position), total: Double(model.steps.count))
                    .tint(Palette.brand)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    switch model.step {
                    case .patient: PatientStep(model: model)
                    case .clinical: ClinicalStep(model: model)
                    case .facility: FacilityStep(model: model)
                    case .review: ReviewStep(model: model)
                    }
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)

            HStack(spacing: 12) {
                if model.step != model.firstStep {
                    Button("Back") {
                        hideKeyboard()
                        model.back()
                    }
                    .buttonStyle(SecondaryButtonStyle())
                    .frame(maxWidth: 110)
                }
                if model.step == .review {
                    Button {
                        Task {
                            if let sent = await model.send() {
                                app.toast = initialDraft.isReroute ? "Sent to another facility" : "Referral sent"
                                dismiss()
                                app.open(referralId: sent.id)
                            }
                        }
                    } label: {
                        if model.sending { ProgressView().tint(.white) } else { Text(model.sendLabel) }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(model.sending)
                } else {
                    Button("Next") {
                        hideKeyboard()
                        model.next()
                    }
                    .buttonStyle(PrimaryButtonStyle())
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(.regularMaterial)
        }
    }
}

@MainActor
func hideKeyboard() {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
}

// MARK: - Step 1: patient

struct PatientStep: View {
    @Bindable var model: NewReferralModel

    var body: some View {
        if let banner = captureBanner {
            Notice(text: banner)
        }

        SectionTitle("Patient")
        Card {
            Field("Patient reference", error: model.problems[.patientReference],
                  helper: "Use the facility's reference or file number. Never the patient's name.") {
                TextField("For example MHC-2026-0413", text: $model.draft.patientReference)
                    .accessibilityLabel("Patient reference")
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                    .textFieldStyle(.roundedBorder)
            }
            Field("Age", error: model.problems[.age]) {
                NumberField(value: $model.draft.observations.age, unit: "yrs")
            }
            Field("Pregnancy status", error: model.problems[.pregnancyStatus]) {
                HStack(spacing: 8) {
                    ForEach(PregnancyStatus.allCases) { status in
                        ChoiceChip(label: status.label,
                                   selected: model.draft.observations.pregnancyStatus == status) {
                            model.setPregnancyStatus(status)
                        }
                    }
                }
            }
            if model.draft.observations.pregnancyStatus != .postpartum {
                Field("Gestation (optional)", error: model.problems[.gestation]) {
                    NumberField(value: $model.draft.observations.gestationWeeks, unit: "wks")
                }
            }
            HStack(alignment: .top, spacing: 12) {
                Field("Gravida (optional)", error: model.problems[.gravida]) {
                    NumberField(value: $model.draft.observations.gravida)
                }
                Field("Parity (optional)", error: model.problems[.parity]) {
                    NumberField(value: $model.draft.observations.parity)
                }
            }
        }

        SectionTitle("Emergency")
        Card {
            Field("Type of emergency", error: model.problems[.emergency]) {
                VStack(spacing: 0) {
                    ForEach(EmergencyType.allCases) { type in
                        Button {
                            model.setEmergency(type)
                        } label: {
                            HStack {
                                Image(systemName: model.draft.emergency == type ? "largecircle.fill.circle" : "circle")
                                    .foregroundStyle(Palette.brand)
                                Text(type.label).foregroundStyle(Palette.text)
                                Spacer()
                            }
                            .padding(.vertical, 9)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            Field("Urgency", error: model.problems[.urgency],
                  helper: "How quickly does this patient need the receiving facility?") {
                VStack(spacing: 8) {
                    ForEach(Urgency.allCases) { urgency in
                        let selected = model.draft.observations.urgency == urgency
                        Button {
                            model.draft.observations.urgency = urgency
                            model.problems[.urgency] = nil
                        } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(urgency.label).font(.headline)
                                Text(urgency.hint).font(.footnote)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .foregroundStyle(selected ? urgency.tone.content : Palette.text)
                            .background(selected ? urgency.tone.container : Palette.cardMuted,
                                        in: RoundedRectangle(cornerRadius: 12))
                            .overlay(RoundedRectangle(cornerRadius: 12)
                                .stroke(selected ? urgency.tone.content.opacity(0.4) : .clear, lineWidth: 1.5))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var captureBanner: String? {
        guard let source = model.draft.captureSource else { return nil }
        if model.draft.captureUnread {
            return "The form could not be filled in automatically. The text is in the clinical notes on the next step."
        }
        switch (source, model.isDemo) {
        case (.speech, true):
            return "Demo mode: filled in by simple rules on this phone, not by AI. Check every field."
        case (.photo, true):
            return "Demo mode: read from your photo by simple rules on this phone, not by AI. Check every field against the note."
        case (.speech, false):
            return "Filled in from what you said. Speech can be misheard: check every field before sending."
        case (.photo, false):
            return "Filled in from your photo. Handwriting can be misread: check every field against the note before sending."
        }
    }
}

// MARK: - Step 2: clinical picture

struct ClinicalStep: View {
    @Bindable var model: NewReferralModel

    var body: some View {
        SectionTitle("Vital signs")
        Card {
            Text("Enter what you have measured. Leave the rest blank.")
                .font(.footnote)
                .foregroundStyle(Palette.textMuted)
            Field("Blood pressure", error: model.problems[.bloodPressure]) {
                HStack(spacing: 8) {
                    NumberField(value: $model.draft.observations.bpSystolic, prompt: "Systolic")
                    Text("/").font(.title3).foregroundStyle(Palette.textMuted)
                    NumberField(value: $model.draft.observations.bpDiastolic, prompt: "Diastolic", unit: "mmHg")
                }
            }
            HStack(alignment: .top, spacing: 12) {
                Field("Pulse", error: model.problems[.pulse]) {
                    NumberField(value: $model.draft.observations.pulse, unit: "bpm")
                }
                Field("Resp rate", error: model.problems[.respRate]) {
                    NumberField(value: $model.draft.observations.respRate, unit: "/min")
                }
            }
            HStack(alignment: .top, spacing: 12) {
                Field("Temp", error: model.problems[.temperature]) {
                    DecimalField(value: $model.draft.observations.temperature, unit: "°C")
                }
                Field("SpO₂", error: model.problems[.spo2]) {
                    NumberField(value: $model.draft.observations.spo2, unit: "%")
                }
            }
        }

        SectionTitle("Clinical notes")
        Card {
            Field("What is happening, and what have you done?", error: model.problems[.notes],
                  helper: "Write as you would say it on the phone. Shorthand is fine.") {
                TextEditor(text: $model.draft.clinicalNotes)
                    .accessibilityLabel("Clinical notes")
                    .frame(minHeight: 140)
                    .padding(6)
                    .scrollContentBackground(.hidden)
                    .background(Palette.cardMuted, in: RoundedRectangle(cornerRadius: 10))
            }
            Field("Interventions already given",
                  helper: "Optional. For example: IV fluids, oxytocin, magnesium sulphate.") {
                TextField("", text: $model.draft.interventions, axis: .vertical)
                    .accessibilityLabel("Interventions already given")
                    .lineLimit(2...5)
                    .textFieldStyle(.roundedBorder)
            }
        }

        SectionTitle("Handover summary")
        Card {
            summary
        }
    }

    @ViewBuilder
    private var summary: some View {
        let shown = model.draft.structuredNote ?? model.pendingSummary
        if let shown {
            StructuredNoteView(note: shown)
            if model.summaryIsStale {
                Notice(text: "Your notes changed after this summary was written, so it will not be sent. Write it again or discard it.")
            } else if model.draft.structuredNote != nil {
                Notice(text: "Attached. It will be sent together with your own notes.", tone: .good,
                       symbol: "checkmark.circle")
            } else {
                Text("Check this against your notes. It is attached only if you choose.")
                    .font(.footnote)
                    .foregroundStyle(Palette.textMuted)
            }
            HStack(spacing: 12) {
                if model.summaryIsStale {
                    Button("Write it again") { Task { await model.structureNotes() } }
                        .buttonStyle(PrimaryButtonStyle())
                } else if model.draft.structuredNote == nil {
                    Button("Attach summary") { model.attachSummary() }
                        .buttonStyle(PrimaryButtonStyle())
                }
                Button(model.draft.structuredNote != nil && !model.summaryIsStale ? "Remove" : "Discard") {
                    model.discardSummary()
                }
                .buttonStyle(SecondaryButtonStyle())
            }
            .disabled(model.structuring)
        } else {
            Text(model.isDemo
                 ? "Optional. In this demo the summary is made on the phone by simple rules, not by AI."
                 : "Optional. AI arranges your notes into a handover summary. Only the notes text is sent: no patient reference and no facility. You check the summary before attaching it, and your own notes are always sent as well.")
                .font(.footnote)
                .foregroundStyle(Palette.textMuted)
            Button {
                hideKeyboard()
                Task { await model.structureNotes() }
            } label: {
                if model.structuring {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("Preparing a summary…")
                    }
                } else {
                    Label("Organise notes into a summary", systemImage: "text.badge.checkmark")
                }
            }
            .buttonStyle(SecondaryButtonStyle())
            .disabled(model.structuring)
        }
        if let error = model.structureError {
            Text(error).font(.footnote).foregroundStyle(Palette.error)
        }
    }
}

// MARK: - Step 3: receiving facility

struct FacilityStep: View {
    @Bindable var model: NewReferralModel

    var body: some View {
        SectionTitle("What the patient needs")
        Card {
            Text(needsHint).font(.footnote).foregroundStyle(Palette.textMuted)
            FlowLayout(spacing: 8) {
                ForEach(Capability.allCases) { capability in
                    ChoiceChip(label: capability.label,
                               selected: model.draft.requiredResources.contains(capability)) {
                        model.toggleNeed(capability)
                    }
                }
            }
            Toggle("Include facilities reporting limited readiness", isOn: $model.draft.allowLimited)
                .font(.subheadline)
                .tint(Palette.brand)
        }
        .task(id: MatchQuery(needs: model.draft.requiredResources, allowLimited: model.draft.allowLimited)) {
            await model.loadMatches()
        }

        SectionTitle("Choose the receiving facility")
        if let problem = model.problems[.facility] {
            Text(problem).font(.subheadline).foregroundStyle(Palette.error)
        }
        results
    }

    private struct MatchQuery: Hashable {
        var needs: [Capability]
        var allowLimited: Bool
    }

    private var needsHint: String {
        if model.draft.isReroute {
            return "Choose another facility for this referral. Facilities that already declined are marked."
        }
        if let emergency = model.draft.emergency, !model.draft.resourcesEdited, emergency != .other {
            return "Suggested for \(emergency.label.lowercased()). Adjust to fit this patient."
        }
        return "Facilities below are checked against what you select here."
    }

    @ViewBuilder
    private var results: some View {
        switch model.matchState {
        case .noNeeds:
            StateMessage(symbol: "hand.tap", title: "Select what the patient needs",
                         message: "Facilities are matched on the services you select above.")
        case .loading:
            ProgressView().frame(maxWidth: .infinity).padding(24)
        case .failed(let message):
            StateMessage(symbol: "wifi.exclamationmark", title: "Could not load facilities", message: message) {
                Task { await model.loadMatches() }
            }
        case .loaded:
            if model.matches.isEmpty {
                StateMessage(symbol: "building.2", title: "No eligible facility right now",
                             message: "No facility with these verified services has reported them available in the last 12 hours. Try fewer needs, include limited readiness, or phone a facility directly.")
            } else {
                let count = model.matches.count
                Text((count == 1 ? "1 facility is eligible for this patient."
                                 : "\(count) facilities are eligible for this patient.")
                     + (model.maxFacilities > 1 ? " Choose up to \(model.maxFacilities) to ask together." : ""))
                    .font(.subheadline)
                    .foregroundStyle(Palette.textMuted)
                ForEach(model.matches) { match in
                    Button {
                        model.toggleFacility(match)
                    } label: {
                        MatchCard(match: match, selected: model.isSelected(match))
                    }
                    .buttonStyle(.plain)
                }
                if model.maxFacilities > 1, model.draft.receivingFacilityIds.count == model.maxFacilities {
                    Text("You can ask up to \(model.maxFacilities) facilities at once. Tap a chosen one to remove it.")
                        .font(.footnote)
                        .foregroundStyle(Palette.textMuted)
                }
            }
            if !model.draft.isReroute {
                Button("Send without a facility and escalate to county") { model.chooseEscalation() }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.top, 4)
            }
        }
    }
}

struct MatchCard: View {
    var match: FacilityMatch
    var selected: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(match.facility.name).font(.headline).foregroundStyle(Palette.text)
                    Text(Format.facilityMeta(match.facility)).font(.subheadline).foregroundStyle(Palette.textMuted)
                }
                Spacer()
                Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                    .font(.title2)
                    .foregroundStyle(selected ? Palette.brand : Palette.outline)
            }
            HStack(spacing: 6) {
                if match.limited.isEmpty {
                    Pill(text: "Reports ready", tone: .good, symbol: "checkmark")
                } else {
                    Pill(text: "\(match.limited.count) limited", tone: .pending, symbol: "exclamationmark")
                }
                if match.declined {
                    Pill(text: "Already declined this patient", tone: .bad)
                }
            }
            VStack(alignment: .leading, spacing: 3) {
                ForEach(match.relevant) { resource in
                    let status = match.statuses[resource] ?? .unknown
                    HStack(spacing: 6) {
                        Text("\(resource.label):").font(.subheadline).foregroundStyle(Palette.text)
                        Text(status.label).font(.subheadline.bold()).foregroundStyle(status.color)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(selected ? Palette.brandContainer.opacity(0.45) : Palette.card, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16)
            .stroke(selected ? Palette.brand : Palette.outline.opacity(0.5), lineWidth: selected ? 2 : 0.5))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

// MARK: - Step 4: check and send

struct ReviewStep: View {
    var model: NewReferralModel

    var body: some View {
        let draft = model.draft
        SectionTitle("Sending to")
        Card {
            if draft.escalateWithoutFacility {
                Text("No receiving facility").font(.headline)
                Text("This referral will be recorded and escalated to the county referral coordinator.")
                    .font(.subheadline)
                    .foregroundStyle(Palette.textMuted)
            } else {
                ForEach(model.selectedMatches) { match in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(match.facility.name).font(.headline)
                        Text(Format.facilityMeta(match.facility)).font(.subheadline).foregroundStyle(Palette.textMuted)
                        if !match.limited.isEmpty {
                            Text("Reports limited: \(match.limited.map(\.label).joined(separator: ", ")). Call to confirm before moving the patient.")
                                .font(.footnote)
                                .foregroundStyle(Palette.caution)
                        }
                        if match.declined {
                            Text("This facility already declined this referral.")
                                .font(.footnote)
                                .foregroundStyle(Palette.error)
                        }
                    }
                }
                if draft.receivingFacilityIds.count > 1 {
                    Divider()
                    Text("Asked together. The first to accept takes the patient, and the others are told straight away that they are no longer needed.")
                        .font(.footnote)
                        .foregroundStyle(Palette.textMuted)
                }
            }
        }

        SectionTitle("Patient")
        Card {
            HStack(alignment: .top) {
                Text(draft.emergency?.label ?? "").font(.headline)
                Spacer()
                if let urgency = draft.observations.urgency {
                    Pill(text: urgency.label, tone: urgency.tone)
                }
            }
            Text("Patient ref \(draft.patientReference)").font(.subheadline.weight(.medium))
            Text(Format.patientDetails(draft.observations)).font(.subheadline)
        }

        SectionTitle("Clinical picture")
        Card {
            Text(Format.vitals(draft.observations)).font(.subheadline.weight(.medium))
            Text(draft.clinicalNotes)
            if !draft.interventions.isEmpty {
                Text("Interventions given: \(draft.interventions)")
            }
            if draft.structuredNote != nil, !model.summaryIsStale {
                Label("Structured summary attached", systemImage: "text.badge.checkmark")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Palette.brand)
            }
            Divider()
            Text("Needs: \(draft.requiredResources.isEmpty ? "None specified" : draft.requiredResources.map(\.label).joined(separator: ", "))")
                .font(.subheadline)
        }

        if draft.escalateWithoutFacility {
            Notice(text: "No facility will have agreed to receive this patient. Keep the patient under your care and keep phoning until a facility accepts.",
                   tone: .bad, symbol: "exclamationmark.triangle")
        } else {
            Notice(text: "Sending asks the facility to accept. Wait for their acceptance before the patient leaves, unless you have agreed it with them by phone.",
                   tone: .transit, symbol: "info.circle")
        }
        if let error = model.sendError {
            Text(error).font(.subheadline).foregroundStyle(Palette.error)
        }
    }
}

// MARK: - Form pieces

/// A labelled form field with optional helper text and an error line.
struct Field<Content: View>: View {
    var label: String
    var error: String?
    var helper: String?
    @ViewBuilder var content: Content

    init(_ label: String, error: String? = nil, helper: String? = nil, @ViewBuilder content: () -> Content) {
        self.label = label
        self.error = error
        self.helper = helper
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.subheadline.weight(.semibold))
            content.environment(\.fieldLabel, label)
            if let error {
                Label(error, systemImage: "exclamationmark.circle.fill")
                    .font(.footnote)
                    .foregroundStyle(Palette.error)
            } else if let helper {
                Text(helper).font(.footnote).foregroundStyle(Palette.textMuted)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct FieldLabelKey: EnvironmentKey {
    static let defaultValue = ""
}

extension EnvironmentValues {
    /// The label of the form field a control sits in, read out by VoiceOver.
    var fieldLabel: String {
        get { self[FieldLabelKey.self] }
        set { self[FieldLabelKey.self] = newValue }
    }
}

/// A whole-number field. The value updates on every keystroke, so nothing is lost if the
/// keyboard is still up when Next is tapped.
struct NumberField: View {
    @Binding var value: Int?
    var prompt = ""
    var unit: String?
    @State private var text = ""
    @Environment(\.fieldLabel) private var fieldLabel

    var body: some View {
        HStack(spacing: 6) {
            TextField(prompt, text: $text)
                .accessibilityLabel(prompt.isEmpty ? fieldLabel : "\(fieldLabel), \(prompt)")
                .keyboardType(.numberPad)
                .textFieldStyle(.roundedBorder)
                .frame(minWidth: 60)
            if let unit {
                Text(unit).font(.subheadline).foregroundStyle(Palette.textMuted)
            }
        }
        .onAppear { text = value.map(String.init) ?? "" }
        .onChange(of: text) {
            let digits = String(text.filter(\.isNumber).prefix(3))
            if digits != text { text = digits }
            value = Int(digits)
        }
        .onChange(of: value) {
            if value != Int(text) { text = value.map(String.init) ?? "" }
        }
    }
}

/// A one-decimal number field, used for temperature.
struct DecimalField: View {
    @Binding var value: Double?
    var unit: String?
    @State private var text = ""
    @Environment(\.fieldLabel) private var fieldLabel

    var body: some View {
        HStack(spacing: 6) {
            TextField("", text: $text)
                .accessibilityLabel(fieldLabel)
                .keyboardType(.decimalPad)
                .textFieldStyle(.roundedBorder)
                .frame(minWidth: 60)
            if let unit {
                Text(unit).font(.subheadline).foregroundStyle(Palette.textMuted)
            }
        }
        .onAppear { text = value.map { Format.temperature($0) } ?? "" }
        .onChange(of: text) {
            value = Double(text.replacingOccurrences(of: ",", with: "."))
        }
        .onChange(of: value) {
            if value != Double(text.replacingOccurrences(of: ",", with: ".")) {
                text = value.map { Format.temperature($0) } ?? ""
            }
        }
    }
}

struct ChoiceChip: View {
    var label: String
    var selected: Bool
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if selected {
                    Image(systemName: "checkmark").imageScale(.small)
                }
                Text(label)
            }
            .font(.subheadline.weight(.medium))
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .foregroundStyle(selected ? Palette.onBrandContainer : Palette.text)
            .background(selected ? Palette.brandContainer : Palette.cardMuted, in: Capsule())
            .overlay(Capsule().stroke(selected ? Palette.brand : Palette.outline, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Lays children out left to right, wrapping onto new lines as needed.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: proposal.width ?? rows.width, height: rows.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let arranged = arrange(subviews, width: bounds.width)
        for (index, origin) in arranged.origins.enumerated() {
            subviews[index].place(at: CGPoint(x: bounds.minX + origin.x, y: bounds.minY + origin.y),
                                  proposal: .unspecified)
        }
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> (origins: [CGPoint], width: CGFloat, height: CGFloat) {
        var origins: [CGPoint] = []
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var widest: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            origins.append(CGPoint(x: x, y: y))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            widest = max(widest, x - spacing)
        }
        return (origins, widest, y + rowHeight)
    }
}
