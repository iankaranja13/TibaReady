package com.tibaready.app.ui.common;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.tibaready.app.R;
import com.tibaready.app.data.model.Capability;
import com.tibaready.app.data.model.DeclineReason;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.EscalationReason;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.ReadinessResource;
import com.tibaready.app.data.model.ReadinessStatus;
import com.tibaready.app.data.model.ReferralEvent;
import com.tibaready.app.data.model.ReferralStatus;
import com.tibaready.app.data.model.Urgency;

/** Display names for the model's enums. Kept out of the model so it stays free of Android resources. */
public final class Labels {

    private Labels() {
    }

    @StringRes
    public static int status(@NonNull ReferralStatus status) {
        switch (status) {
            case SUBMITTED:
                return R.string.status_submitted;
            case AWAITING_RESPONSE:
                return R.string.status_awaiting_response;
            case ACCEPTED:
                return R.string.status_accepted;
            case DECLINED:
                return R.string.status_declined;
            case TRANSFERRED:
                return R.string.status_transferred;
            case IN_TRANSIT:
                return R.string.status_in_transit;
            case ARRIVED:
                return R.string.status_arrived;
            case COMPLETED:
                return R.string.status_completed;
            case ESCALATED:
                return R.string.status_escalated;
            default:
                return R.string.status_unknown;
        }
    }

    @StringRes
    public static int urgency(@NonNull Urgency urgency) {
        switch (urgency) {
            case CRITICAL:
                return R.string.urgency_critical;
            case STABLE:
                return R.string.urgency_stable;
            default:
                return R.string.urgency_urgent;
        }
    }

    @StringRes
    public static int urgencyHint(@NonNull Urgency urgency) {
        switch (urgency) {
            case CRITICAL:
                return R.string.urgency_critical_hint;
            case STABLE:
                return R.string.urgency_stable_hint;
            default:
                return R.string.urgency_urgent_hint;
        }
    }

    @StringRes
    public static int emergency(@NonNull EmergencyType type) {
        switch (type) {
            case PPH:
                return R.string.emergency_pph;
            case APH:
                return R.string.emergency_aph;
            case ECLAMPSIA:
                return R.string.emergency_eclampsia;
            case OBSTRUCTED_LABOUR:
                return R.string.emergency_obstructed_labour;
            case SEPSIS:
                return R.string.emergency_sepsis;
            case NEONATAL:
                return R.string.emergency_neonatal;
            default:
                return R.string.emergency_other;
        }
    }

    @StringRes
    public static int capability(@NonNull Capability capability) {
        switch (capability) {
            case BLOOD_TRANSFUSION:
                return R.string.capability_blood_transfusion;
            case OPERATING_THEATRE:
                return R.string.capability_operating_theatre;
            case ANAESTHESIA:
                return R.string.capability_anaesthesia;
            case OBSTETRIC_SERVICES:
                return R.string.capability_obstetric_services;
            case MATERNITY:
                return R.string.capability_maternity;
            case CRITICAL_CARE:
                return R.string.capability_critical_care;
            case NEONATAL_CARE:
                return R.string.capability_neonatal_care;
            case LABORATORY:
                return R.string.capability_laboratory;
            case BEMONC:
                return R.string.capability_bemonc;
            default:
                return R.string.capability_cemonc;
        }
    }

    @StringRes
    public static int resource(@NonNull ReadinessResource resource) {
        switch (resource) {
            case BLOOD_TRANSFUSION:
                return R.string.resource_blood_transfusion;
            case OPERATING_THEATRE:
                return R.string.resource_operating_theatre;
            case ANAESTHESIA:
                return R.string.resource_anaesthesia;
            case OBSTETRIC_STAFF:
                return R.string.resource_obstetric_staff;
            case MATERNITY_BEDS:
                return R.string.resource_maternity_beds;
            case CRITICAL_CARE:
                return R.string.resource_critical_care;
            default:
                return R.string.resource_neonatal_support;
        }
    }

    @StringRes
    public static int readiness(@NonNull ReadinessStatus status) {
        switch (status) {
            case AVAILABLE:
                return R.string.readiness_available;
            case LIMITED:
                return R.string.readiness_limited;
            case UNAVAILABLE:
                return R.string.readiness_unavailable;
            default:
                return R.string.readiness_unknown;
        }
    }

    @StringRes
    public static int pregnancy(@NonNull PregnancyStatus status) {
        switch (status) {
            case ANTENATAL:
                return R.string.pregnancy_antenatal;
            case IN_LABOUR:
                return R.string.pregnancy_in_labour;
            default:
                return R.string.pregnancy_postpartum;
        }
    }

    @StringRes
    public static int declineReason(@NonNull DeclineReason reason) {
        switch (reason) {
            case BLOOD_UNAVAILABLE:
                return R.string.decline_blood_unavailable;
            case THEATRE_UNAVAILABLE:
                return R.string.decline_theatre_unavailable;
            case SPECIALIST_UNAVAILABLE:
                return R.string.decline_specialist_unavailable;
            case MATERNITY_CAPACITY:
                return R.string.decline_maternity_capacity;
            case SERVICE_UNAVAILABLE:
                return R.string.decline_service_unavailable;
            default:
                return R.string.decline_other;
        }
    }

    @StringRes
    public static int escalationReason(@NonNull EscalationReason reason) {
        switch (reason) {
            case NO_ELIGIBLE_FACILITY:
                return R.string.escalation_no_eligible_facility;
            case MULTIPLE_DECLINES:
                return R.string.escalation_multiple_declines;
            case NO_RESPONSE:
                return R.string.escalation_no_response;
            case RESOURCES_UNAVAILABLE:
                return R.string.escalation_resources_unavailable;
            case READINESS_UNKNOWN:
                return R.string.escalation_readiness_unknown;
            default:
                return R.string.escalation_other;
        }
    }

    /** The timeline heading for an event type, or 0 for a type this app version does not know. */
    @StringRes
    public static int event(@Nullable String eventType) {
        if (eventType == null) {
            return 0;
        }
        switch (eventType) {
            case ReferralEvent.RELEASED:
                return R.string.event_released;
            case ReferralEvent.CREATED:
                return R.string.event_created;
            case ReferralEvent.SUBMITTED:
                return R.string.event_submitted;
            case ReferralEvent.FACILITY_NOTIFIED:
                return R.string.event_facility_notified;
            case ReferralEvent.REVIEWED:
                return R.string.event_reviewed;
            case ReferralEvent.ACCEPTED:
                return R.string.event_accepted;
            case ReferralEvent.DECLINED:
                return R.string.event_declined;
            case ReferralEvent.TRANSFERRED:
                return R.string.event_transferred;
            case ReferralEvent.IN_TRANSIT:
                return R.string.event_in_transit;
            case ReferralEvent.ARRIVED:
                return R.string.event_arrived;
            case ReferralEvent.COMPLETED:
                return R.string.event_completed;
            case ReferralEvent.ESCALATED:
                return R.string.event_escalated;
            case ReferralEvent.COORDINATION:
                return R.string.event_coordination;
            default:
                return 0;
        }
    }

    /** A staff role as the backend names it ("on_call_obstetrician"), in words. */
    @NonNull
    public static String role(@NonNull Context context, @Nullable String roleKey) {
        if (roleKey == null) {
            return context.getString(R.string.role_staff);
        }
        switch (roleKey) {
            case "nurse":
                return context.getString(R.string.role_nurse);
            case "clinical_officer":
                return context.getString(R.string.role_clinical_officer);
            case "doctor":
                return context.getString(R.string.role_doctor);
            case "on_call_obstetrician":
                return context.getString(R.string.role_on_call_obstetrician);
            case "maternity_in_charge":
                return context.getString(R.string.role_maternity_in_charge);
            case "facility_referral_coordinator":
                return context.getString(R.string.role_facility_referral_coordinator);
            default:
                return context.getString(R.string.role_staff);
        }
    }
}
