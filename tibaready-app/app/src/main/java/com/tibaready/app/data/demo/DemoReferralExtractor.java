package com.tibaready.app.data.demo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tibaready.app.data.model.CaptureRequest;
import com.tibaready.app.data.model.EmergencyType;
import com.tibaready.app.data.model.ExtractedReferral;
import com.tibaready.app.data.model.PregnancyStatus;
import com.tibaready.app.data.model.Urgency;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline stand-in for the extraction service, used only in demo mode so the speak and scan flows
 * can be explored without a backend. Speech is matched against a few fixed phrasings; it does not
 * understand what was said. A photo cannot be read at all without the service, so it returns a
 * fixed sample patient. Either way the form says the result is sample output.
 */
public final class DemoReferralExtractor {

    private static final int I = Pattern.CASE_INSENSITIVE;
    private static final Pattern AGE = Pattern.compile("\\b(\\d{1,2})[\\s-]*(?:years?|yrs?|y/?o)\\b", I);
    private static final Pattern BP = Pattern.compile(
            "\\b(?:bp|blood pressure)\\D{0,15}(\\d{2,3})\\s*(?:/|over|on)\\s*(\\d{2,3})", I);
    private static final Pattern PULSE = Pattern.compile("\\b(?:pulse|heart rate|hr)\\D{0,10}(\\d{2,3})", I);
    private static final Pattern RESP = Pattern.compile(
            "\\b(?:resp(?:iratory)? rate|respirations?|rr)\\D{0,10}(\\d{1,2})", I);
    private static final Pattern TEMP = Pattern.compile(
            "\\btemp(?:erature)?\\D{0,10}(\\d{2}(?:[.,]\\d)?)", I);
    private static final Pattern SPO2 = Pattern.compile(
            "\\b(?:spo2|sp o2|sats?|saturations?|oxygen)\\D{0,15}(\\d{2,3})", I);
    private static final Pattern GESTATION = Pattern.compile("\\b(\\d{1,2})\\s*(?:weeks|wks|/40)", I);
    private static final Pattern GRAVIDA = Pattern.compile("\\bgravida\\s*(\\d{1,2})", I);
    private static final Pattern PARA = Pattern.compile("\\bpara\\s*(\\d{1,2})", I);
    private static final Pattern G_P = Pattern.compile("\\bg\\s?(\\d{1,2})\\s?p\\s?(\\d{1,2})\\b", I);

    private DemoReferralExtractor() {
    }

    @NonNull
    public static ExtractedReferral extract(@NonNull CaptureRequest request) {
        return request.isPhoto() ? samplePatient() : fromSpeech(request.transcript);
    }

    @NonNull
    static ExtractedReferral fromSpeech(@Nullable String transcript) {
        ExtractedReferral out = new ExtractedReferral();
        out.generatedBy = ExtractedReferral.SOURCE_DEMO;
        String said = transcript == null ? "" : transcript.trim();
        String lower = said.toLowerCase(Locale.ENGLISH);
        out.clinicalNotes = said;

        out.patientAge = firstInt(AGE, said);
        out.gestationWeeks = firstInt(GESTATION, said);
        out.gravida = firstInt(GRAVIDA, said);
        out.parity = firstInt(PARA, said);
        Matcher gp = G_P.matcher(said);
        if (out.gravida == null && gp.find()) {
            out.gravida = Integer.valueOf(gp.group(1));
            out.parity = Integer.valueOf(gp.group(2));
        }
        Matcher bp = BP.matcher(said);
        if (bp.find()) {
            out.bpSystolic = Integer.valueOf(bp.group(1));
            out.bpDiastolic = Integer.valueOf(bp.group(2));
        }
        out.pulse = firstInt(PULSE, said);
        out.respRate = firstInt(RESP, said);
        out.spo2 = firstInt(SPO2, said);
        Matcher temp = TEMP.matcher(said);
        if (temp.find()) {
            out.temperature = Double.valueOf(temp.group(1).replace(',', '.'));
        }

        out.emergencyType = emergency(lower);
        out.pregnancyStatus = pregnancyStatus(lower, out.emergencyType);
        if (PregnancyStatus.POSTPARTUM.key.equals(out.pregnancyStatus)) {
            out.gestationWeeks = null;
        }
        if (lower.contains("critical")) {
            out.urgency = Urgency.CRITICAL.key;
        } else if (lower.contains("urgent")) {
            out.urgency = Urgency.URGENT.key;
        } else if (lower.contains("stable")) {
            out.urgency = Urgency.STABLE.key;
        }
        return out;
    }

    @NonNull
    private static ExtractedReferral samplePatient() {
        ExtractedReferral out = new ExtractedReferral();
        out.generatedBy = ExtractedReferral.SOURCE_DEMO;
        out.patientAge = 27;
        out.pregnancyStatus = PregnancyStatus.POSTPARTUM.key;
        out.gravida = 3;
        out.parity = 3;
        out.emergencyType = EmergencyType.PPH.key;
        out.urgency = Urgency.CRITICAL.key;
        out.bpSystolic = 88;
        out.bpDiastolic = 52;
        out.pulse = 128;
        out.clinicalNotes = "Delivered 40 min ago. Heavy bleeding, estimated 900 ml. Uterus not well"
                + " contracted. Oxytocin 10 IU IM given, IV fluids running. Need theatre and blood.";
        return out;
    }

    @Nullable
    private static String emergency(@NonNull String lower) {
        if (containsAny(lower, "pph", "postpartum haemorrhage", "postpartum hemorrhage", "post-partum h")) {
            return EmergencyType.PPH.key;
        }
        if (containsAny(lower, "aph", "antepartum")) {
            return EmergencyType.APH.key;
        }
        if (containsAny(lower, "eclampsia")) {
            return EmergencyType.ECLAMPSIA.key;
        }
        if (containsAny(lower, "obstructed", "prolonged labour", "prolonged labor")) {
            return EmergencyType.OBSTRUCTED_LABOUR.key;
        }
        if (containsAny(lower, "sepsis")) {
            return EmergencyType.SEPSIS.key;
        }
        if (containsAny(lower, "newborn", "neonat", "baby not breathing")) {
            return EmergencyType.NEONATAL.key;
        }
        return null;
    }

    @Nullable
    private static String pregnancyStatus(@NonNull String lower, @Nullable String emergencyType) {
        if (containsAny(lower, "postpartum", "post-partum", "delivered", "after delivery")
                || EmergencyType.PPH.key.equals(emergencyType)) {
            return PregnancyStatus.POSTPARTUM.key;
        }
        if (containsAny(lower, "in labour", "in labor", "contractions")) {
            return PregnancyStatus.IN_LABOUR.key;
        }
        if (containsAny(lower, "antenatal", "pregnant", "weeks")) {
            return PregnancyStatus.ANTENATAL.key;
        }
        return null;
    }

    @Nullable
    private static Integer firstInt(@NonNull Pattern pattern, @NonNull String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private static boolean containsAny(@NonNull String haystack, @NonNull String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
