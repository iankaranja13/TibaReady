# TibaReady (Android)

Native Android app for maternal emergency referral coordination between health facilities.
A referring facility sends a referral, sees which facilities are ready for what the patient
needs, and sees whether the receiving facility has **explicitly accepted** before the patient
moves. A receiving facility reviews incoming referrals, accepts or declines them, and keeps its
own readiness up to date.

Java, XML layouts, Material 3, Retrofit/OkHttp. No Kotlin, no Compose.

## Running it

Open the folder in Android Studio, or from a terminal (JDK 17 or newer):

    ./gradlew :app:assembleDebug
    ./gradlew :app:testDebugUnitTest

The backend address is read from `local.properties` (not committed) or the environment:

    api.baseUrl=https://your-host/api/v1/          # or TIBAREADY_API_BASE_URL

* **Blank**: demo mode. The app runs on in-memory sample data, labelled as a demo on every
  screen. Nothing is sent anywhere.
* **Set**: the app talks to the TibaReady Django API (`/api/v1/`, JWT sign-in).

Debug builds may use plain `http` only for `localhost`, `127.0.0.1` (a phone with
`adb reverse tcp:8000 tcp:8000`) and `10.0.2.2` (the emulator's host). Release builds refuse
all cleartext traffic, so a release build needs an `https` address.

## How the app maps to the backend

| App | Backend |
|---|---|
| Sign in | `POST auth/login/`, then `GET auth/me/` and the user's facility |
| Token renewal | `POST auth/refresh/`, before expiry and once after a 401 |
| Referral list and detail | `GET referrals/`, `GET referrals/{id}/` |
| New referral | `POST referrals/` |
| Accept / decline | `POST referrals/{id}/decision/` |
| Handed to transport, on the way, arrived, completed, escalated | `POST referrals/{id}/status/` |
| Find another facility after a decline | `POST referrals/{id}/reroute/` |
| Eligible facilities for a patient | `GET referrals/match/` |
| Facility directory, own readiness | `GET facilities/`, `GET facilities/{id}/`, `POST facilities/{id}/readiness/` |
| AI note structuring | `POST referrals/draft-ai/` |

Which side of a referral a user is on is worked out per referral from their facility. What a
user may do follows the backend's rules (`domain/ReferralPolicy`); the server remains the
authority and the app only uses the rules to decide which buttons to show.

Fields the backend has no column for (age, pregnancy status, urgency, vital signs) are sent in
the free-form `clinical_observations` object under these keys: `age_years`,
`pregnancy_status`, `gestation_weeks`, `gravida`, `parity`, `urgency`, `bp_systolic`,
`bp_diastolic`, `pulse`, `resp_rate`, `temperature_c`, `spo2`.

## Structure

    app/src/main/java/com/tibaready/app/
      core/        results, errors, time helpers
      data/model/  the API's objects
      data/remote/ Retrofit client, token handling, error mapping
      data/demo/   in-memory backend with the same rules, for demo mode
      data/repo/   repository interfaces the screens depend on
      domain/      who may do what, list tabs, form validation
      notify/      in-app alerts for changes made elsewhere
      ui/          screens (MVVM: Activity/Fragment + ViewModel)
      di/          ServiceLocator: picks the API or the demo backend

## Privacy and safety

* The app never asks for or sends a patient's name: referrals carry a patient reference.
* There is no Claude API key in the app. AI structuring runs on the backend; the app sends it
  only the notes text and a language code, and an AI summary is attached to a referral only
  after the clinician has read it and chosen to (`clinician_confirmed`).
* A readiness report older than 12 hours is shown as unknown, never as available.
* Sending is not acceptance: the app says "awaiting response" until the receiving facility
  accepts, and the referring side cannot record the patient leaving before that.
* Tokens are kept in encrypted storage; request logging (debug builds only) records the method
  and path, never headers' tokens or bodies. Backups of app data are disabled.

## Known limits

* **No push or live updates.** The backend has no push channel, so the app re-reads the list
  while it is open and raises alerts from the differences. Nothing arrives while the app is
  closed. A referral that needs an answer still needs a phone call if it is urgent.
* **Speak and Scan fill the form only in demo mode.** The backend has no endpoint that turns a
  transcript or a photo into form fields. Against the real backend, Speak puts the transcript
  into the clinical notes for the nurse to complete, and Scan reports that it cannot read the
  note. A photo of a paper note may show a patient's name, so an endpoint for it needs care.
* **Asking several facilities at once is demo only.** The backend holds one receiving facility
  per referral. In demo mode up to three can be asked and the first to accept takes the
  patient; against the real backend one facility is asked at a time.
* The backend has no cancel, no "seen by" marker, no password reset and no sign-out call, so
  the app has none of those (signing out discards the tokens on the phone).
* County-level accounts (no facility) cannot use this app; they are told so at sign-in.
* The suggested needs for each emergency type and the vital-sign ranges used for validation
  are starting points and need clinical review before real use.
