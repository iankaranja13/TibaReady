import AVFoundation
import Observation
import Speech
import SwiftUI

/// Listens through the microphone and turns speech into text, on the phone where it can.
@MainActor
@Observable
final class SpeechCapture {
    enum State: Equatable {
        case idle, listening, paused
        case blocked(String)
    }

    private(set) var state: State = .idle
    /// Everything heard so far in finished phrases. Editable by hand while paused.
    var committed = ""
    /// The phrase being heard right now, which may still change.
    private(set) var partial = ""

    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-GB")) ?? SFSpeechRecognizer()
    private let engine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?

    var transcript: String {
        [committed, partial].filter { !$0.isEmpty }.joined(separator: " ")
    }

    func start() async {
        guard state != .listening else { return }
        #if targetEnvironment(simulator)
        // The simulator has no dependable microphone, and starting audio there can abort the app.
        state = .blocked("The simulator cannot listen. Type what you would say, then tap Done.")
        return
        #else
        guard let recognizer, recognizer.isAvailable else {
            state = .blocked("Speech recognition is not available on this phone right now. Type what you would say, or enter the referral by hand.")
            return
        }
        let speechAllowed = await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0 == .authorized) }
        }
        let micAllowed = await AVAudioApplication.requestRecordPermission()
        guard speechAllowed, micAllowed else {
            state = .blocked("TibaReady is not allowed to use the microphone or speech recognition. Allow both in Settings, type what you would say, or enter the referral by hand.")
            return
        }
        do {
            try beginListening(recognizer)
            state = .listening
        } catch {
            stopAudio()
            state = .blocked("The microphone could not be started. Type what you would say, or enter the referral by hand.")
        }
        #endif
    }

    func pause() {
        guard state == .listening else { return }
        commitPartial()
        stopAudio()
        state = .paused
    }

    func clear() {
        committed = ""
        partial = ""
    }

    private func beginListening(_ recognizer: SFSpeechRecognizer) throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .measurement, options: .duckOthers)
        try session.setActive(true, options: .notifyOthersOnDeactivation)

        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        // Keep the audio on the phone whenever the phone can recognise speech by itself.
        if recognizer.supportsOnDeviceRecognition {
            request.requiresOnDeviceRecognition = true
        }
        self.request = request

        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
            request.append(buffer)
        }
        engine.prepare()
        try engine.start()

        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            let text = result?.bestTranscription.formattedString
            let finished = result?.isFinal ?? false
            Task { @MainActor [weak self] in
                self?.heard(text: text, finished: finished, failed: error != nil, request: request)
            }
        }
    }

    private func heard(text: String?, finished: Bool, failed: Bool, request: SFSpeechAudioBufferRecognitionRequest) {
        // Ignore late callbacks from a session that has already been replaced or stopped.
        guard request === self.request else { return }
        if let text {
            partial = text
        }
        guard finished || failed else { return }
        // A recognition session ends after a pause or a time limit. Keep what was heard and,
        // if the user has not paused, carry on listening in a new session.
        commitPartial()
        stopAudio()
        guard state == .listening, let recognizer else { return }
        do {
            try beginListening(recognizer)
        } catch {
            state = .paused
        }
    }

    private func commitPartial() {
        guard !partial.isEmpty else { return }
        committed = transcript
        partial = ""
    }

    private func stopAudio() {
        if engine.isRunning {
            engine.stop()
        }
        engine.inputNode.removeTap(onBus: 0)
        request?.endAudio()
        task?.cancel()
        request = nil
        task = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

/// Speak the referral as you would on the phone; the form opens filled in.
struct SpeakView: View {
    var onDraft: (ReferralDraft) -> Void

    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var capture = SpeechCapture()
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                transcriptArea
                statusLine
                micButton
                Text(app.isDemo
                     ? "Demo mode: the form is filled in on this phone by simple rules, not by AI. Nothing is sent."
                     : "Leave out the patient's name. Your words are sent to an AI service to fill in the form, and you check it before anything goes to another facility.")
                    .font(.footnote)
                    .foregroundStyle(Palette.textMuted)
                    .multilineTextAlignment(.center)
                HStack(spacing: 12) {
                    Button("Start again") { capture.clear() }
                        .buttonStyle(SecondaryButtonStyle())
                        .disabled(capture.transcript.isEmpty || working)
                    Button {
                        Task { await finish() }
                    } label: {
                        if working { ProgressView().tint(.white) } else { Text("Done") }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .accessibilityIdentifier("speak-done")
                    .disabled(capture.transcript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || working)
                }
                Button("Enter by hand") {
                    capture.pause()
                    onDraft(ReferralDraft())
                }
                .font(.subheadline.weight(.semibold))
            }
            .padding(16)
            .background(Palette.surface)
            .navigationTitle("Speak")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") {
                        capture.pause()
                        dismiss()
                    }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Done") { hideKeyboard() }
                }
            }
        }
        .task { await capture.start() }
        .onDisappear { capture.pause() }
    }

    @ViewBuilder
    private var transcriptArea: some View {
        if capture.state == .listening {
            ScrollView {
                Text(capture.transcript.isEmpty ? prompt : capture.transcript)
                    .font(capture.transcript.isEmpty ? .body : .title3)
                    .foregroundStyle(capture.transcript.isEmpty ? Palette.textMuted : Palette.text)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
            }
            .frame(maxHeight: .infinity)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 16))
        } else {
            // While not listening the text can be corrected or typed by hand.
            ZStack(alignment: .topLeading) {
                TextEditor(text: $capture.committed)
                    .accessibilityLabel("What you said")
                    .font(.title3)
                    .padding(8)
                    .scrollContentBackground(.hidden)
                if capture.committed.isEmpty {
                    Text(prompt)
                        .foregroundStyle(Palette.textMuted)
                        .padding(14)
                        .allowsHitTesting(false)
                }
            }
            .frame(maxHeight: .infinity)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 16))
        }
    }

    private var prompt: String {
        """
        Say it as you would on the phone:

        • the patient's age
        • pregnant, in labour or delivered, and how many weeks
        • what is wrong and how urgent it is
        • blood pressure, pulse and other readings
        • what you have done so far
        """
    }

    @ViewBuilder
    private var statusLine: some View {
        if let failure {
            Text(failure).font(.subheadline).foregroundStyle(Palette.error).multilineTextAlignment(.center)
        } else {
            switch capture.state {
            case .listening:
                Label("Listening…", systemImage: "waveform").font(.subheadline.weight(.semibold))
                    .foregroundStyle(Palette.brand)
            case .paused:
                Text("Paused. Tap the microphone to carry on, or correct the text above.")
                    .font(.subheadline).foregroundStyle(Palette.textMuted).multilineTextAlignment(.center)
            case .blocked(let message):
                Text(message).font(.subheadline).foregroundStyle(Palette.caution).multilineTextAlignment(.center)
            case .idle:
                Text(" ").font(.subheadline)
            }
        }
    }

    private var micButton: some View {
        let listening = capture.state == .listening
        return Button {
            if listening {
                capture.pause()
            } else {
                hideKeyboard()
                Task { await capture.start() }
            }
        } label: {
            Image(systemName: listening ? "pause.fill" : "mic.fill")
                .font(.system(size: 30))
                .foregroundStyle(.white)
                .frame(width: 76, height: 76)
                .background(listening ? Palette.unavailable : Palette.brand, in: Circle())
        }
        .accessibilityLabel(listening ? "Pause listening" : "Start listening")
    }

    private func finish() async {
        capture.pause()
        hideKeyboard()
        working = true
        failure = nil
        defer { working = false }
        let said = capture.transcript
        do {
            let read = try await app.backend.extractReferral(fromSpeech: said)
            onDraft(DraftPrefill.draft(from: read, source: .speech))
        } catch {
            // Keep what was said even when it could not be read into fields.
            var read = ExtractedReferral()
            read.clinicalNotes = said
            onDraft(DraftPrefill.draft(from: read, source: .speech))
        }
    }
}
