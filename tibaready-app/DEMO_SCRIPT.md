# TibaReady demo: Speak

## Steps
1. Open TibaReady and tap **Enter as a referring nurse**.
2. Tap **Speak** and allow the microphone the first time.
3. Read the script below at a normal pace.
4. Tap **Done**. The form opens filled in; tap **Next** to show the vitals and notes on step 2.

## Script to read aloud

> This patient is 27 years old. She delivered 40 minutes ago and has a postpartum haemorrhage.
> She is still bleeding heavily. Blood pressure 88 over 52. Pulse 128. Temperature 36.8.
> Oxygen saturation 94 percent. Respiratory rate 24. I have given oxytocin and started IV fluids.
> This is critical. She needs blood and theatre.

## What should fill in

| Step | Field | Value |
|---|---|---|
| 1 | Age | 27 |
| 1 | Pregnancy status | Postpartum |
| 1 | Type of emergency | Postpartum haemorrhage |
| 1 | Urgency | Critical |
| 2 | BP | 88 / 52 |
| 2 | Pulse | 128 |
| 2 | Resp rate | 24 |
| 2 | Temp | 36.8 |
| 2 | SpO2 | 94 |
| 2 | Clinical notes | Everything you said |

## Before you present
- The form shows a banner: "Demo mode: filled in by simple rules on this phone, not by AI."
  The Claude step is deferred with the backend.
- The patient field on step 1 stays blank on purpose. Type a reference such as
  `SYN-PPH-2026-001` to get past it (the field is "Patient reference" in the Django build and
  "Patient name" in the earlier one; never use a real name).
- Stick to the wording. The rules match fixed phrases such as "blood pressure ... over ...",
  "pulse", "years old" and "critical".
- If a number is misheard, tap **Start again** and re-read.
- Keep Wi-Fi or data on: speech recognition may need it on this phone.
- Scan in demo mode opens the form with fixed sample details, not what is in the photo.
  `demo/sample-referral-note.png` is written to match those details.

## Asking several facilities (demo mode only)
1. On step 3, tap two or three facilities, then send ("Send to 3 facilities").
2. Stay on the referral screen. After about 9 seconds one facility accepts: the phone shows an
   "Accepted by ..." notification and the screen names the facilities told they are no longer needed.

- Bonde County Referral Hospital never answers by itself; it is the facility the demo's
  receiving doctor works at. Pick at least one other facility.
- The first non-Bonde facility you tapped is the one that accepts.
- Against the real backend only one facility can be asked for now.
