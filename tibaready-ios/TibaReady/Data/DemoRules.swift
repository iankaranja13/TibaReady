import Foundation

/// Fills in the form from spoken or scanned text using fixed phrase rules, on the device.
/// This is the demo stand-in for the AI step on the server: it only recognises set wording
/// such as "blood pressure 88 over 52", "pulse 128", "27 years old" and "critical".
enum DemoReferralExtractor {
    private static let age = regex(#"\b(\d{1,2})[\s-]*(?:years?|yrs?|y/?o)\b"#)
    private static let bp = regex(#"\b(?:bp|blood pressure)\D{0,15}(\d{2,3})\s*(?:/|over|on)\s*(\d{2,3})"#)
    private static let pulse = regex(#"\b(?:pulse|heart rate|hr)\D{0,10}(\d{2,3})"#)
    private static let resp = regex(#"\b(?:resp(?:iratory)? rate|respirations?|rr)\D{0,10}(\d{1,2})"#)
    private static let temp = regex(#"\btemp(?:erature)?\D{0,10}(\d{2}(?:[.,]\d)?)"#)
    private static let spo2 = regex(#"\b(?:spo2|sp o2|sats?|saturations?|oxygen)\D{0,15}(\d{2,3})"#)
    private static let gestation = regex(#"\b(\d{1,2})\s*(?:weeks|wks|/40)"#)
    private static let gravida = regex(#"\bgravida\s*(\d{1,2})"#)
    private static let para = regex(#"\bpara\s*(\d{1,2})"#)
    private static let gAndP = regex(#"\bg\s?(\d{1,2})\s?p\s?(\d{1,2})\b"#)
    // Used for scanned forms only, where a value may not sit next to its label.
    private static let bareBp = regex(#"\b(\d{2,3})\s*/\s*(\d{2,3})\b"#)
    private static let bareBpm = regex(#"\b(\d{2,3})\s*bpm\b"#)

    static func fromSpeech(_ transcript: String) -> ExtractedReferral {
        extract(transcript, scanned: false)
    }

    /// Text read from a photographed note. Labels and values can come out of order, so a few
    /// extra patterns are tried and any reading outside a believable range is dropped.
    static func fromScan(_ text: String) -> ExtractedReferral {
        extract(text, scanned: true)
    }

    private static func extract(_ raw: String, scanned: Bool) -> ExtractedReferral {
        let said = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = said.lowercased()
        var out = ExtractedReferral()
        out.clinicalNotes = said
        var obs = ClinicalObservations()

        obs.age = firstInt(age, said)
        obs.gestationWeeks = firstInt(gestation, said)
        obs.gravida = firstInt(gravida, said)
        obs.parity = firstInt(para, said)
        if obs.gravida == nil, let groups = groups(gAndP, said), groups.count == 2 {
            obs.gravida = Int(groups[0])
            obs.parity = Int(groups[1])
        }
        if let groups = groups(bp, said) ?? (scanned ? groups(bareBp, said) : nil), groups.count == 2 {
            obs.bpSystolic = Int(groups[0])
            obs.bpDiastolic = Int(groups[1])
        }
        // On a scanned form the number after the word "pulse" may belong to the next box,
        // so a reading written with its unit ("128 bpm") is trusted first.
        obs.pulse = (scanned ? firstInt(bareBpm, said) : nil) ?? firstInt(pulse, said)
        obs.respRate = firstInt(resp, said)
        obs.spo2 = firstInt(spo2, said)
        if let value = groups(temp, said)?.first {
            obs.temperature = Double(value.replacingOccurrences(of: ",", with: "."))
        }

        out.emergency = emergency(lower)
        obs.pregnancyStatus = pregnancyStatus(lower, emergency: out.emergency)
        if obs.pregnancyStatus == .postpartum {
            obs.gestationWeeks = nil
        }
        if lower.contains("critical") {
            obs.urgency = .critical
        } else if lower.contains("urgent") {
            obs.urgency = .urgent
        } else if lower.contains("stable") {
            obs.urgency = .stable
        }

        if scanned {
            dropUnbelievable(&obs)
        }
        out.observations = obs
        return out
    }

    private static func dropUnbelievable(_ obs: inout ClinicalObservations) {
        if let age = obs.age, !(10...60).contains(age) { obs.age = nil }
        if let weeks = obs.gestationWeeks, !(4...45).contains(weeks) { obs.gestationWeeks = nil }
        if let systolic = obs.bpSystolic, let diastolic = obs.bpDiastolic,
           !(40...300).contains(systolic) || !(20...200).contains(diastolic) || diastolic >= systolic {
            obs.bpSystolic = nil
            obs.bpDiastolic = nil
        }
        if let pulse = obs.pulse, !(20...250).contains(pulse) { obs.pulse = nil }
        if let rate = obs.respRate, !(4...80).contains(rate) { obs.respRate = nil }
        if let temp = obs.temperature, !(30.0...45.0).contains(temp) { obs.temperature = nil }
        if let spo2 = obs.spo2, !(50...100).contains(spo2) { obs.spo2 = nil }
    }

    private static func emergency(_ lower: String) -> EmergencyType? {
        if containsAny(lower, "pph", "postpartum haemorrhage", "postpartum hemorrhage", "post-partum h") {
            return .pph
        }
        if containsAny(lower, "aph", "antepartum") { return .aph }
        if containsAny(lower, "eclampsia") { return .eclampsia }
        if containsAny(lower, "obstructed", "prolonged labour", "prolonged labor") { return .obstructedLabour }
        if containsAny(lower, "sepsis") { return .sepsis }
        if containsAny(lower, "newborn", "neonat", "baby not breathing") { return .neonatal }
        return nil
    }

    private static func pregnancyStatus(_ lower: String, emergency: EmergencyType?) -> PregnancyStatus? {
        if containsAny(lower, "postpartum", "post-partum", "delivered", "after delivery") || emergency == .pph {
            return .postpartum
        }
        if containsAny(lower, "in labour", "in labor", "contractions") { return .inLabour }
        if containsAny(lower, "antenatal", "pregnant", "weeks") { return .antenatal }
        return nil
    }

    private static func regex(_ pattern: String) -> NSRegularExpression {
        // The patterns are fixed, so a failure here is a programming error.
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern, options: [.caseInsensitive])
    }

    /// The capture groups of the first match, or nil when there is no match.
    private static func groups(_ regex: NSRegularExpression, _ text: String) -> [String]? {
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, range: range) else { return nil }
        return (1..<match.numberOfRanges).compactMap { index in
            Range(match.range(at: index), in: text).map { String(text[$0]) }
        }
    }

    private static func firstInt(_ regex: NSRegularExpression, _ text: String) -> Int? {
        groups(regex, text)?.first.flatMap { Int($0) }
    }
}

/// Arranges free-text notes into a handover summary by keyword, on the device.
/// The demo stand-in for the AI summary the server produces.
enum DemoNoteStructurer {
    private static let summaryLimit = 220

    static func structure(_ rawNotes: String) -> StructuredNote {
        let notes = rawNotes.trimmingCharacters(in: .whitespacesAndNewlines)
        var situation: [String] = []
        var background: [String] = []
        var observations: [String] = []

        for sentence in sentences(notes) {
            let lower = sentence.lowercased()
            if containsAny(lower, "bp ", "bp:", "blood pressure", "pulse", "temp", "spo2", "sats", "resp",
                           "fundus", "uterus", "pallor", "pale", "fhr", "fetal heart", "ml", "urine") {
                observations.append(sentence)
            } else if containsAny(lower, "anc", "previous", "history", "hx", "known", "para ", "gravida",
                                  "g1", "g2", "g3", "g4", "g5", "weeks", "lmp") {
                background.append(sentence)
            } else {
                situation.append(sentence)
            }
        }

        var note = StructuredNote()
        note.isDemo = true
        note.situation = situation.isEmpty ? nil : situation.joined(separator: " ")
        note.background = background.isEmpty ? nil : background.joined(separator: " ")
        note.observations = observations.isEmpty ? nil : observations.joined(separator: " ")

        let lower = notes.lowercased()
        let checks: [(String, [String])] = [
            ("Blood pressure", ["bp", "blood pressure"]),
            ("Pulse", ["pulse", "heart rate", " hr "]),
            ("Gestation", ["weeks", "/40", "gestation", "term"]),
            ("Interventions given", ["given", "started", "administered", "commenced", "inserted"]),
            ("Time of onset", ["ago", "since", "at ", "onset"]),
        ]
        note.missingFields = checks.filter { !containsAny(lower, $0.1) }.map(\.0)
        note.summaryEn = notes.count > summaryLimit
            ? String(notes.prefix(summaryLimit)).trimmingCharacters(in: .whitespaces) + "…"
            : notes
        return note
    }

    private static func sentences(_ text: String) -> [String] {
        var result: [String] = []
        var current = ""
        for character in text {
            if character.isNewline {
                result.append(current)
                current = ""
                continue
            }
            // A sentence ends at . ! or ? once the next character is a space.
            if character == " ", let last = current.last, ".!?".contains(last) {
                result.append(current)
                current = ""
                continue
            }
            current.append(character)
        }
        result.append(current)
        return result.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }
}

private func containsAny(_ haystack: String, _ needles: String...) -> Bool {
    containsAny(haystack, needles)
}

private func containsAny(_ haystack: String, _ needles: [String]) -> Bool {
    needles.contains { haystack.contains($0) }
}
