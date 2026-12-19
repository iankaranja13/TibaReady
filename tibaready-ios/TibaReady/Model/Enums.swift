import Foundation

// Raw values match the keys used by the TibaReady backend API, so the same types can be
// decoded from the server later without a mapping layer.

enum ReadinessResource: String, CaseIterable, Identifiable, Hashable {
    case bloodTransfusion = "blood_transfusion"
    case operatingTheatre = "operating_theatre"
    case anaesthesia
    case obstetricStaff = "obstetric_staff"
    case maternityBeds = "maternity_beds"
    case criticalCare = "critical_care"
    case neonatalSupport = "neonatal_support"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .bloodTransfusion: return "Blood for transfusion"
        case .operatingTheatre: return "Operating theatre"
        case .anaesthesia: return "Anaesthesia"
        case .obstetricStaff: return "Obstetric staff"
        case .maternityBeds: return "Maternity beds"
        case .criticalCare: return "Critical care"
        case .neonatalSupport: return "Newborn support"
        }
    }
}

enum ReadinessStatus: String, CaseIterable, Hashable {
    case available, limited, unavailable, unknown

    var label: String {
        switch self {
        case .available: return "Available"
        case .limited: return "Limited"
        case .unavailable: return "Unavailable"
        case .unknown: return "Unknown"
        }
    }

    /// The three states a facility can report. "Unknown" is never entered by hand.
    static let reportable: [ReadinessStatus] = [.available, .limited, .unavailable]
}

enum Capability: String, CaseIterable, Identifiable, Hashable {
    case bloodTransfusion = "blood_transfusion"
    case operatingTheatre = "operating_theatre"
    case anaesthesia
    case obstetricServices = "obstetric_services"
    case maternity
    case criticalCare = "critical_care"
    case neonatalCare = "neonatal_care"
    case laboratory
    case bemonc
    case cemonc

    var id: String { rawValue }

    /// The live readiness line that says whether this service can be used right now.
    var resource: ReadinessResource? {
        switch self {
        case .bloodTransfusion: return .bloodTransfusion
        case .operatingTheatre: return .operatingTheatre
        case .anaesthesia: return .anaesthesia
        case .obstetricServices: return .obstetricStaff
        case .maternity: return .maternityBeds
        case .criticalCare: return .criticalCare
        case .neonatalCare: return .neonatalSupport
        case .laboratory, .bemonc, .cemonc: return nil
        }
    }

    var label: String {
        switch self {
        case .bloodTransfusion: return "Blood transfusion"
        case .operatingTheatre: return "Operating theatre"
        case .anaesthesia: return "Anaesthesia"
        case .obstetricServices: return "Obstetric services"
        case .maternity: return "Maternity beds"
        case .criticalCare: return "Critical care"
        case .neonatalCare: return "Newborn care"
        case .laboratory: return "Laboratory"
        case .bemonc: return "BEmONC"
        case .cemonc: return "CEmONC"
        }
    }
}

enum EmergencyType: String, CaseIterable, Identifiable, Hashable {
    case pph = "postpartum_haemorrhage"
    case aph = "antepartum_haemorrhage"
    case eclampsia = "pre_eclampsia_eclampsia"
    case obstructedLabour = "obstructed_labour"
    case sepsis = "maternal_sepsis"
    case neonatal = "neonatal_emergency"
    case other

    var id: String { rawValue }

    var label: String {
        switch self {
        case .pph: return "Postpartum haemorrhage"
        case .aph: return "Antepartum haemorrhage"
        case .eclampsia: return "Severe pre-eclampsia or eclampsia"
        case .obstructedLabour: return "Obstructed or prolonged labour"
        case .sepsis: return "Maternal sepsis"
        case .neonatal: return "Neonatal emergency"
        case .other: return "Other maternal emergency"
        }
    }

    /// Suggested needs for this emergency. The clinician can change them.
    var typicalNeeds: [Capability] {
        switch self {
        case .pph: return [.bloodTransfusion, .operatingTheatre, .obstetricServices]
        case .aph: return [.bloodTransfusion, .operatingTheatre, .anaesthesia, .obstetricServices]
        case .eclampsia: return [.obstetricServices, .criticalCare]
        case .obstructedLabour: return [.operatingTheatre, .anaesthesia, .obstetricServices]
        case .sepsis: return [.obstetricServices, .criticalCare]
        case .neonatal: return [.neonatalCare]
        case .other: return []
        }
    }
}

enum Urgency: String, CaseIterable, Identifiable, Hashable {
    case critical, urgent, stable

    var id: String { rawValue }

    var label: String {
        switch self {
        case .critical: return "Critical"
        case .urgent: return "Urgent"
        case .stable: return "Stable"
        }
    }

    var hint: String {
        switch self {
        case .critical: return "Life-threatening now. Needs intervention on arrival."
        case .urgent: return "Serious. Needs specialist care soon, but is holding for the moment."
        case .stable: return "Needs a higher-level facility, and is stable for transfer."
        }
    }
}

enum PregnancyStatus: String, CaseIterable, Identifiable, Hashable {
    case antenatal
    case inLabour = "in_labour"
    case postpartum

    var id: String { rawValue }

    var label: String {
        switch self {
        case .antenatal: return "Antenatal"
        case .inLabour: return "In labour"
        case .postpartum: return "Postpartum"
        }
    }
}

enum ReferralStatus: String, Hashable {
    case submitted
    case awaitingResponse = "awaiting_response"
    case accepted
    case declined
    case transferred
    case inTransit = "in_transit"
    case arrived
    case completed
    case escalated

    var label: String {
        switch self {
        case .submitted: return "Submitted"
        case .awaitingResponse: return "Awaiting response"
        case .accepted: return "Accepted"
        case .declined: return "Declined"
        case .transferred: return "Handed to transport"
        case .inTransit: return "On the way"
        case .arrived: return "Arrived"
        case .completed: return "Completed"
        case .escalated: return "Escalated"
        }
    }

    /// A facility has agreed and the patient is expected or has arrived.
    var isPlaced: Bool {
        self == .accepted || self == .transferred || self == .inTransit || self == .arrived
    }
}

enum DeclineReason: String, CaseIterable, Identifiable, Hashable {
    case bloodUnavailable = "blood_unavailable"
    case theatreUnavailable = "theatre_unavailable"
    case specialistUnavailable = "specialist_unavailable"
    case maternityCapacity = "maternity_capacity"
    case serviceUnavailable = "service_unavailable"
    case other

    var id: String { rawValue }

    var label: String {
        switch self {
        case .bloodUnavailable: return "No blood available"
        case .theatreUnavailable: return "Theatre not available"
        case .specialistUnavailable: return "No specialist available"
        case .maternityCapacity: return "Maternity unit is full"
        case .serviceUnavailable: return "Service not available"
        case .other: return "Other reason"
        }
    }
}

enum EscalationReason: String, CaseIterable, Identifiable, Hashable {
    case noEligibleFacility = "no_eligible_facility"
    case multipleDeclines = "multiple_declines"
    case noResponse = "no_response"
    case resourcesUnavailable = "resources_unavailable"
    case readinessUnknown = "readiness_unknown"
    case other

    var id: String { rawValue }

    var label: String {
        switch self {
        case .noEligibleFacility: return "No eligible facility found"
        case .multipleDeclines: return "Declined by more than one facility"
        case .noResponse: return "No response from the receiving facility"
        case .resourcesUnavailable: return "Needed resources unavailable"
        case .readinessUnknown: return "Facility readiness is unknown"
        case .other: return "Other reason"
        }
    }
}

enum ReferralEventType: String, Hashable {
    case created, submitted
    case facilityNotified = "facility_notified"
    case reviewed, accepted, released, declined, transferred
    case inTransit = "in_transit"
    case arrived, completed, escalated, coordination

    var label: String {
        switch self {
        case .created: return "Referral sent"
        case .submitted: return "Referral submitted"
        case .facilityNotified: return "Receiving facility notified"
        case .reviewed: return "Reviewed by receiving facility"
        case .accepted: return "Accepted"
        case .released: return "Other facilities told they are no longer needed"
        case .declined: return "Declined"
        case .transferred: return "Patient handed to transport"
        case .inTransit: return "Patient on the way"
        case .arrived: return "Patient arrived"
        case .completed: return "Referral completed"
        case .escalated: return "Escalated to county"
        case .coordination: return "Coordinator update"
        }
    }
}

enum ReferralSide {
    case referring, receiving
}
