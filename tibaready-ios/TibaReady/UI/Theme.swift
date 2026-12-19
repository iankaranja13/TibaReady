import SwiftUI

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255,
                  opacity: 1)
    }
}

/// The app's colours. Change them here and every screen follows.
enum Palette {
    static let brand = Color(hex: 0x006B5F)
    static let brandContainer = Color(hex: 0x9EF2E3)
    static let onBrandContainer = Color(hex: 0x00201C)
    static let surface = Color(hex: 0xF4FBF8)
    static let card = Color.white
    static let cardMuted = Color(hex: 0xEFF5F2)
    static let outline = Color(hex: 0xBEC9C5)
    static let text = Color(hex: 0x161D1B)
    static let textMuted = Color(hex: 0x3F4947)
    static let error = Color(hex: 0xBA1A1A)
    static let caution = Color(hex: 0x8A5A00)

    static let available = Color(hex: 0x18692F)
    static let limited = Color(hex: 0x7A5300)
    static let unavailable = Color(hex: 0xB3261E)
}

/// A background and text colour that go together, for pills and headline cards.
struct Tone {
    var container: Color
    var content: Color

    static let pending = Tone(container: Color(hex: 0xFFEFC9), content: Color(hex: 0x5C4300))
    static let good = Tone(container: Color(hex: 0xC7F0CF), content: Color(hex: 0x0B4A1E))
    static let bad = Tone(container: Color(hex: 0xFFDAD6), content: Color(hex: 0x7A0C0C))
    static let transit = Tone(container: Color(hex: 0xD6E3FF), content: Color(hex: 0x0A3A78))
    static let arrived = Tone(container: Color(hex: 0xCCE8E2), content: Color(hex: 0x05352E))
    static let neutral = Tone(container: Color(hex: 0xE3EAE7), content: Color(hex: 0x3F4947))
    static let critical = Tone(container: Color(hex: 0xB3261E), content: .white)
    static let urgent = Tone(container: Color(hex: 0xFFDDB5), content: Color(hex: 0x5F3300))
    static let stable = Tone(container: Color(hex: 0xD9E3F0), content: Color(hex: 0x263645))
}

extension ReferralStatus {
    var tone: Tone {
        switch self {
        case .awaitingResponse: return .pending
        case .accepted: return .good
        case .declined, .escalated: return .bad
        case .transferred, .inTransit: return .transit
        case .arrived: return .arrived
        case .completed, .submitted: return .neutral
        }
    }

    var symbol: String {
        switch self {
        case .awaitingResponse: return "hourglass"
        case .accepted: return "checkmark.circle.fill"
        case .declined: return "xmark.circle.fill"
        case .escalated: return "exclamationmark.triangle.fill"
        case .transferred, .inTransit: return "box.truck.fill"
        case .arrived, .completed: return "checkmark.seal.fill"
        case .submitted: return "info.circle.fill"
        }
    }
}

extension Urgency {
    var tone: Tone {
        switch self {
        case .critical: return .critical
        case .urgent: return .urgent
        case .stable: return .stable
        }
    }
}

extension ReadinessStatus {
    var tone: Tone {
        switch self {
        case .available: return .good
        case .limited: return .pending
        case .unavailable: return .bad
        case .unknown: return .neutral
        }
    }

    var color: Color {
        switch self {
        case .available: return Palette.available
        case .limited: return Palette.limited
        case .unavailable: return Palette.unavailable
        case .unknown: return Palette.textMuted
        }
    }
}

struct Pill: View {
    var text: String
    var tone: Tone
    var symbol: String?

    var body: some View {
        HStack(spacing: 4) {
            if let symbol {
                Image(systemName: symbol).imageScale(.small)
            }
            Text(text)
        }
        .font(.caption.weight(.semibold))
        .padding(.horizontal, 10)
        .padding(.vertical, 4)
        .background(tone.container, in: Capsule())
        .foregroundStyle(tone.content)
    }
}

struct Card<Content: View>: View {
    var background: Color = Palette.card
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(background, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Palette.outline.opacity(0.5), lineWidth: 0.5))
    }
}

struct SectionTitle: View {
    var text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        Text(text)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(Palette.textMuted)
            .textCase(.uppercase)
            .accessibilityAddTraits(.isHeader)
    }
}

/// A coloured notice: used for capture warnings, stale readiness and similar.
struct Notice: View {
    var text: String
    var tone: Tone = .pending
    var symbol = "exclamationmark.circle"

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: symbol)
            Text(text).font(.subheadline)
            Spacer(minLength: 0)
        }
        .padding(12)
        .foregroundStyle(tone.content)
        .background(tone.container, in: RoundedRectangle(cornerRadius: 12))
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    var color: Color = Palette.brand
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .frame(maxWidth: .infinity, minHeight: 50)
            .padding(.horizontal, 12)
            .background(isEnabled ? color : Palette.outline, in: RoundedRectangle(cornerRadius: 14))
            .foregroundStyle(.white)
            .opacity(configuration.isPressed ? 0.8 : 1)
    }
}

struct SecondaryButtonStyle: ButtonStyle {
    var color: Color = Palette.brand

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .frame(maxWidth: .infinity, minHeight: 50)
            .padding(.horizontal, 12)
            .background(RoundedRectangle(cornerRadius: 14).stroke(color, lineWidth: 1.5))
            .foregroundStyle(color)
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

/// Loading, failure and empty states shared by the list screens.
struct StateMessage: View {
    var symbol: String
    var title: String
    var message: String
    var retry: (() -> Void)?

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: symbol).font(.largeTitle).foregroundStyle(Palette.textMuted)
            Text(title).font(.headline)
            Text(message).font(.subheadline).foregroundStyle(Palette.textMuted).multilineTextAlignment(.center)
            if let retry {
                Button("Try again", action: retry).buttonStyle(.bordered).tint(Palette.brand)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity)
    }
}

enum Format {
    static func duration(minutes: Int) -> String {
        if minutes < 1 { return "under 1 min" }
        if minutes < 60 { return "\(minutes) min" }
        let hours = minutes / 60
        if hours < 24 { return String(format: "%d h %02d min", hours, minutes % 60) }
        return "\(hours / 24) d \(hours % 24) h"
    }

    static func waiting(since date: Date, now: Date = Date()) -> String {
        duration(minutes: max(0, Int(now.timeIntervalSince(date) / 60)))
    }

    static func ago(_ date: Date, now: Date = Date()) -> String {
        let minutes = max(0, Int(now.timeIntervalSince(date) / 60))
        if minutes < 1 { return "just now" }
        if minutes < 12 * 60 { return duration(minutes: minutes) + " ago" }
        return dateTime(date, now: now)
    }

    static func dateTime(_ date: Date, now: Date = Date()) -> String {
        let calendar = Calendar.current
        let clock = date.formatted(.dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits))
        if calendar.isDate(date, inSameDayAs: now) { return clock }
        if let yesterday = calendar.date(byAdding: .day, value: -1, to: now),
           calendar.isDate(date, inSameDayAs: yesterday) {
            return "Yesterday \(clock)"
        }
        return date.formatted(.dateTime.day().month(.abbreviated)) + ", " + clock
    }

    static func patientDetails(_ obs: ClinicalObservations) -> String {
        var parts: [String] = []
        if let age = obs.age { parts.append("\(age) yrs") }
        if let status = obs.pregnancyStatus {
            if let weeks = obs.gestationWeeks, status != .postpartum {
                parts.append("\(status.label), \(weeks) weeks")
            } else {
                parts.append(status.label)
            }
        } else if let weeks = obs.gestationWeeks {
            parts.append("\(weeks) weeks")
        }
        if let gravida = obs.gravida, let parity = obs.parity {
            parts.append("G\(gravida) P\(parity)")
        } else if let gravida = obs.gravida {
            parts.append("G\(gravida)")
        }
        return parts.joined(separator: " · ")
    }

    static func vitals(_ obs: ClinicalObservations) -> String {
        var parts: [String] = []
        if let systolic = obs.bpSystolic, let diastolic = obs.bpDiastolic { parts.append("BP \(systolic)/\(diastolic)") }
        if let pulse = obs.pulse { parts.append("Pulse \(pulse)") }
        if let rate = obs.respRate { parts.append("RR \(rate)") }
        if let temp = obs.temperature { parts.append("Temp \(temperature(temp)) °C") }
        if let spo2 = obs.spo2 { parts.append("SpO₂ \(spo2)%") }
        return parts.isEmpty ? "No vital signs recorded" : parts.joined(separator: " · ")
    }

    static func temperature(_ value: Double) -> String {
        String(format: "%.1f", value)
    }

    static func facilityMeta(_ facility: Facility) -> String {
        "Level \(facility.level) · \(facility.subCounty)"
    }
}
