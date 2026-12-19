import XCTest

/// Walks through the demo the way an interviewer would, on a simulator or a phone.
/// Run it after changing a screen to see that the main flows still work end to end.
///
/// To keep the screenshots, run with TEST_RUNNER_TIBA_SHOTS=/some/folder in the environment.
final class DemoWalkthroughTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launch()
    }

    override func tearDown() {
        if (testRun?.failureCount ?? 0) > 0 {
            shot("failed-\(name.components(separatedBy: " ").last?.dropLast() ?? "test")")
        }
    }

    /// Nurse sends to two facilities, one accepts by itself, the nurse marks transport;
    /// then the doctor sees it as no longer needed and accepts a waiting referral.
    func testReferralFromBothSides() {
        app.buttons["Enter as a referring nurse"].tap()
        allowSystemAlertIfShown()
        XCTAssertTrue(app.buttons.matching(label("Enter, ")).firstMatch.waitForExistence(timeout: 10))
        shot("01-new-referral-home")

        // Step 1: patient
        app.buttons.matching(label("Enter, ")).firstMatch.tap()
        type("SYN-PPH-2026-001", into: app.textFields["Patient reference"])
        type("27", into: app.textFields["Age"])
        app.buttons["Postpartum"].tap()
        tapWhenVisible(app.buttons["Postpartum haemorrhage"])
        tapWhenVisible(app.buttons.matching(label("Critical")).firstMatch)
        shot("02-step-patient")
        app.buttons["Next"].tap()

        // Step 2: clinical picture
        type("88", into: app.textFields["Blood pressure, Systolic"])
        type("52", into: app.textFields["Blood pressure, Diastolic"])
        type("128", into: app.textFields["Pulse"])
        type("Delivered 40 min ago. Heavy bleeding. BP 88/52, pulse 128. Oxytocin given.",
             into: app.textViews["Clinical notes"])
        app.buttons["Done"].firstMatch.tap()
        app.swipeUp()
        tapWhenVisible(app.buttons["Organise notes into a summary"])
        tapWhenVisible(app.buttons["Attach summary"], timeout: 10)
        shot("03-step-clinical")
        app.buttons["Next"].tap()

        // Step 3: facility. With blood needed only one facility is eligible (the other's blood
        // report is too old), so drop that need to ask two together.
        let county = app.buttons.matching(label("Bonde County Referral Hospital")).firstMatch
        let maternity = app.buttons.matching(label("Tumaini Maternity Hospital")).firstMatch
        XCTAssertTrue(county.waitForExistence(timeout: 10))
        XCTAssertFalse(maternity.exists, "A facility with a stale blood report must not be offered")
        shot("04-step-facility-one-eligible")
        app.buttons["Blood transfusion"].tap()
        XCTAssertTrue(maternity.waitForExistence(timeout: 10))
        tapWhenVisible(maternity)
        tapWhenVisible(county)
        shot("05-step-facility-two-chosen")
        app.buttons["Next"].tap()

        // Step 4: check and send
        XCTAssertTrue(app.buttons["Send to 2 facilities"].waitForExistence(timeout: 5))
        shot("06-step-review")
        app.buttons["Send to 2 facilities"].tap()

        XCTAssertTrue(app.staticTexts["Awaiting response from 2 facilities"].waitForExistence(timeout: 10))
        shot("07-awaiting-two")
        // About nine seconds later the maternity hospital accepts by itself.
        XCTAssertTrue(app.staticTexts["Accepted by Tumaini Maternity Hospital (sample)"]
            .waitForExistence(timeout: 20))
        shot("08-accepted")

        tapWhenVisible(app.buttons["Mark handed to transport"])
        app.alerts.buttons["Yes, handed over"].tap()
        tapWhenVisible(app.buttons["Mark patient on the way"], timeout: 10)
        app.alerts.buttons["Yes, on the way"].tap()
        XCTAssertTrue(app.staticTexts["On the way to Tumaini Maternity Hospital (sample)"]
            .waitForExistence(timeout: 10))
        shot("09-on-the-way")

        // The other side of the same phone.
        app.tabBars.buttons["Profile"].tap()
        tapWhenVisible(app.buttons["Switch to the receiving doctor"])
        XCTAssertTrue(app.tabBars.buttons["Readiness"].waitForExistence(timeout: 10))
        app.tabBars.buttons["Referrals"].tap()
        let waiting = app.buttons.matching(label("Postpartum haemorrhage")).firstMatch
        XCTAssertTrue(waiting.waitForExistence(timeout: 10))
        shot("10-doctor-needs-response")
        waiting.tap()
        XCTAssertTrue(app.staticTexts["Needs your response"].waitForExistence(timeout: 10))
        shot("11-doctor-detail")
        app.buttons["Accept referral"].tap()
        XCTAssertTrue(app.navigationBars["Accept this referral?"].waitForExistence(timeout: 5))
        shot("12-doctor-accept-sheet")
        app.buttons["confirm-accept"].tap()
        XCTAssertTrue(app.staticTexts["Accepted by Bonde County Referral Hospital (sample)"]
            .waitForExistence(timeout: 10))
        shot("13-doctor-accepted")

        // The referral the nurse sent to two facilities shows here as no longer needed.
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["History"].tap()
        XCTAssertTrue(app.staticTexts["No longer needed"].waitForExistence(timeout: 10))
        shot("14-doctor-history")

        app.tabBars.buttons["Readiness"].tap()
        XCTAssertTrue(app.buttons["Confirm still correct"].waitForExistence(timeout: 10))
        shot("15-readiness")
        app.tabBars.buttons["Facilities"].tap()
        XCTAssertTrue(app.staticTexts["Tumaini Maternity Hospital (sample)"].waitForExistence(timeout: 10))
        shot("16-facilities")
    }

    /// The Speak screen fills in the form from the demo script. The words are typed here
    /// because a test cannot talk; on a phone they come from the microphone.
    func testSpeakFillsTheForm() {
        app.buttons["Enter as a referring nurse"].tap()
        allowSystemAlertIfShown()
        let speak = app.buttons.matching(label("Speak, ")).firstMatch
        XCTAssertTrue(speak.waitForExistence(timeout: 10))
        speak.tap()
        allowSystemAlertIfShown()
        allowSystemAlertIfShown()
        if app.buttons["Pause listening"].waitForExistence(timeout: 5) {
            app.buttons["Pause listening"].tap()
        }
        shot("20-speak")
        type("27 years old, delivered 40 minutes ago, postpartum haemorrhage. Blood pressure 88 over 52. Pulse 128. This is critical.",
             into: app.textViews["What you said"])
        app.buttons["speak-done"].tap()

        let age = app.textFields["Age"]
        XCTAssertTrue(age.waitForExistence(timeout: 10))
        XCTAssertEqual(age.value as? String, "27")
        shot("21-speak-filled-step-1")
        type("SYN-PPH-2026-002", into: app.textFields["Patient reference"])
        app.buttons["Next"].tap()
        XCTAssertEqual(app.textFields["Blood pressure, Systolic"].value as? String, "88")
        XCTAssertEqual(app.textFields["Pulse"].value as? String, "128")
        shot("22-speak-filled-step-2")
    }

    // MARK: - Helpers

    private func label(_ prefix: String) -> NSPredicate {
        NSPredicate(format: "label BEGINSWITH %@", prefix)
    }

    private func type(_ text: String, into field: XCUIElement) {
        tapWhenVisible(field)
        field.typeText(text)
    }

    /// Scrolls up until the element can be tapped, then taps it.
    private func tapWhenVisible(_ element: XCUIElement, timeout: TimeInterval = 5) {
        XCTAssertTrue(element.waitForExistence(timeout: timeout), "Missing: \(element)")
        var swipes = 0
        while (!element.isHittable || element.frame.maxY > app.frame.maxY - 150) && swipes < 6 {
            app.swipeUp(velocity: .slow)
            swipes += 1
        }
        element.tap()
    }

    /// Taps "Allow" on a system permission prompt (notifications, microphone, speech).
    private func allowSystemAlertIfShown() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for title in ["Allow", "OK", "Allow While Using App"] {
            let button = springboard.alerts.buttons[title]
            if button.waitForExistence(timeout: 2) {
                button.tap()
                return
            }
        }
    }

    private func shot(_ name: String) {
        let screenshot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let folder = ProcessInfo.processInfo.environment["TIBA_SHOTS"] {
            try? screenshot.pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent("\(name).png"))
        }
    }
}
