import PhotosUI
import SwiftUI
import Vision
import VisionKit

/// Reads the text out of a photographed note, on the phone. The picture is not stored.
enum NoteReader {
    static func text(in image: UIImage) async -> String {
        guard let cgImage = image.cgImage else { return "" }
        let orientation = CGImagePropertyOrientation(image.imageOrientation)
        return await Task.detached(priority: .userInitiated) {
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = true
            let handler = VNImageRequestHandler(cgImage: cgImage, orientation: orientation)
            try? handler.perform([request])
            let lines = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
            return lines.joined(separator: "\n")
        }.value
    }
}

extension CGImagePropertyOrientation {
    init(_ orientation: UIImage.Orientation) {
        switch orientation {
        case .up: self = .up
        case .down: self = .down
        case .left: self = .left
        case .right: self = .right
        case .upMirrored: self = .upMirrored
        case .downMirrored: self = .downMirrored
        case .leftMirrored: self = .leftMirrored
        case .rightMirrored: self = .rightMirrored
        @unknown default: self = .up
        }
    }
}

/// Photograph a written referral note; the form opens with what could be read.
struct ScanView: View {
    var onDraft: (ReferralDraft) -> Void

    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var showingCamera = false
    @State private var pickedPhoto: PhotosPickerItem?
    @State private var working = false
    @State private var failure: String?
    @State private var openedCameraOnce = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Spacer()
                if working {
                    ProgressView().controlSize(.large)
                    Text("Reading the note…").font(.title3.bold())
                    Text("The form will open with what could be read.").foregroundStyle(Palette.textMuted)
                } else {
                    Image(systemName: "doc.viewfinder").font(.system(size: 64)).foregroundStyle(Palette.brand)
                    if let failure {
                        Text("The note could not be read").font(.title3.bold())
                        Text(failure).foregroundStyle(Palette.textMuted).multilineTextAlignment(.center)
                    } else {
                        Text("Photograph the referral note").font(.title3.bold())
                        Text("Keep the whole page in view and in good light.")
                            .foregroundStyle(Palette.textMuted)
                    }
                }
                Spacer()
                if !working {
                    if VNDocumentCameraViewController.isSupported {
                        Button {
                            showingCamera = true
                        } label: {
                            Label(failure == nil ? "Open the camera" : "Take the photo again", systemImage: "camera.fill")
                        }
                        .buttonStyle(PrimaryButtonStyle())
                    }
                    PhotosPicker(selection: $pickedPhoto, matching: .images) {
                        Label("Choose a photo", systemImage: "photo.on.rectangle")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                    Button("Enter by hand") { onDraft(ReferralDraft()) }
                        .font(.subheadline.weight(.semibold))
                    Text(app.isDemo
                         ? "Demo mode: the note is read on this phone by simple rules, not by AI. The photo is not stored or sent."
                         : "The photo is sent to an AI service to fill in the form. You check the form before anything goes to another facility.")
                        .font(.footnote)
                        .foregroundStyle(Palette.textMuted)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity)
            .background(Palette.surface)
            .navigationTitle("Scan")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
            }
        }
        .fullScreenCover(isPresented: $showingCamera) {
            DocumentCamera { image in
                showingCamera = false
                if let image {
                    Task { await read(image) }
                }
            }
            .ignoresSafeArea()
        }
        .onChange(of: pickedPhoto) {
            guard let item = pickedPhoto else { return }
            pickedPhoto = nil
            Task {
                working = true
                if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) {
                    await read(image)
                } else {
                    working = false
                    failure = "That photo could not be opened. Choose another, or enter the details by hand."
                }
            }
        }
        .onAppear {
            // Go straight to the camera, as the Scan button promises.
            if VNDocumentCameraViewController.isSupported, !openedCameraOnce {
                openedCameraOnce = true
                showingCamera = true
            }
        }
    }

    private func read(_ image: UIImage) async {
        working = true
        failure = nil
        defer { working = false }
        let text = await NoteReader.text(in: image)
        guard text.trimmingCharacters(in: .whitespacesAndNewlines).count >= 10 else {
            failure = "No referral details could be made out. Take the photo again with the whole page in view and in good light, or enter the details by hand."
            return
        }
        do {
            let read = try await app.backend.extractReferral(fromScannedText: text)
            onDraft(DraftPrefill.draft(from: read, source: .photo))
        } catch {
            failure = AppError.message(for: error)
        }
    }
}

/// The system document camera, which finds the page edges and straightens the picture.
struct DocumentCamera: UIViewControllerRepresentable {
    var onFinish: (UIImage?) -> Void

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let controller = VNDocumentCameraViewController()
        controller.delegate = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: VNDocumentCameraViewController, context: Context) {}

    func makeCoordinator() -> Coordinator {
        Coordinator(onFinish: onFinish)
    }

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        let onFinish: (UIImage?) -> Void

        init(onFinish: @escaping (UIImage?) -> Void) {
            self.onFinish = onFinish
        }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController,
                                          didFinishWith scan: VNDocumentCameraScan) {
            onFinish(scan.pageCount > 0 ? scan.imageOfPage(at: 0) : nil)
        }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            onFinish(nil)
        }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController,
                                          didFailWithError error: Error) {
            onFinish(nil)
        }
    }
}
