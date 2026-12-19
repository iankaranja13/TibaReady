# TibaReady for iPhone

A SwiftUI version of the TibaReady app for user interviews and demos. It runs in **demo mode**:
sample facilities and referrals live on the phone, nothing is sent anywhere, and one phone can
play both the referring nurse and the receiving doctor.

Requires Xcode 16 or newer. Runs on iOS 17 and later. No third-party packages.

## Run it

1. Open `TibaReady.xcodeproj` in Xcode.
2. Pick an iPhone simulator or a connected iPhone and press Run.

On a real iPhone, check **Signing & Capabilities** first: the project is set to team
`WCCJ8345G2` and bundle identifier `com.myride.tibaready`. Change either there if they are not
the ones you want.

## Send it to testers (TestFlight)

Once only:

1. Sign in to the Apple developer account in Xcode > Settings > Accounts.
2. In App Store Connect, create an app with this project's bundle identifier.
3. Check the team ID in `ExportOptions.plist` matches the project's.

Then, for each release:

```
./release.sh
```

It archives with a fresh build number and uploads. `./release.sh --no-upload` archives only,
which is a quick way to check signing. The same can be done by hand in Xcode with
Product > Archive, then Distribute App > TestFlight.

TestFlight builds stop working 90 days after upload.

## What is in the demo

- **New tab** (nurse): Speak, Scan or Enter, then a four-step form.
- **Speak** fills the form from fixed phrases such as "blood pressure 88 over 52", "pulse 128",
  "27 years old", "critical". The script in `../tibaready-app/DEMO_SCRIPT.md` works as written.
  The text can be corrected by hand before tapping Done.
- **Scan** reads a photographed note with the phone's own text recognition, then applies the
  same phrase rules. `../tibaready-app/demo/sample-referral-note.png` reads correctly.
- **Asking up to three facilities at once.** About nine seconds after sending, the first
  facility chosen accepts by itself and a notification appears. Bonde County Referral Hospital
  never answers by itself: it is where the demo doctor works, so answer for it by hand.
- **Profile tab**: switch between the nurse and the doctor, or reset the sample data.

Neither Speak nor Scan uses AI in this build; the screens say so.

## Where to change things

| To change | Edit |
|---|---|
| Wording of statuses, emergencies, services | `TibaReady/Model/Enums.swift` |
| Colours | `TibaReady/UI/Theme.swift` |
| Sample facilities and referrals | `seed(now:)` in `TibaReady/Data/DemoBackend.swift` |
| The nine-second automatic acceptance | `simulatedResponseDelay` in `DemoBackend.init` |
| Phrases Speak and Scan recognise | `TibaReady/Data/DemoRules.swift` |
| Who may do what to a referral | `TibaReady/Domain/ReferralRules.swift` |
| Form checks (ranges, required fields) | `DraftValidator` in the same file |
| Screens | `TibaReady/UI/` and `TibaReady/Capture/` |

Files added to the `TibaReady` folder are picked up by Xcode automatically.

## Tests

- `TibaReadyTests`: rules, the demo backend, the phrase rules, and a real text-recognition
  run over the sample note.
- `TibaReadyUITests`: drives the app through a referral from both sides and through Speak.
  Run it after changing a screen. It takes a few minutes.

Run all of them with Product > Test, or:

```
xcodebuild -project TibaReady.xcodeproj -scheme TibaReady \
  -destination 'platform=iOS Simulator,name=iPhone 16,OS=18.3.1' test
```

## Connecting to the Django backend later

Every screen talks to the `Backend` protocol in `TibaReady/Data/Backend.swift`. `DemoBackend`
is the only implementation today. A client for the REST API would be a second one, passed to
`AppModel(backend:)`. The enum raw values already match the API's keys.

## Privacy

- Patients are identified by a reference only; there is no name field.
- Speech is recognised on the phone when the phone supports it. On phones that do not, iOS
  sends the audio to Apple for recognition.
- A scanned photo is read on the phone and is not stored.
- Notifications show the emergency type and the referral reference, nothing else.
