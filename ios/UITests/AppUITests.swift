import XCTest

final class AppUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(sample: Bool = false, focusSeconds: Int? = nil, store: String = UUID().uuidString,
                        textSize: String? = nil, dark: Bool = false) {
        app = XCUIApplication()
        app.launchEnvironment["UI_STORE"] = store
        if sample { app.launchEnvironment["UI_SAMPLE"] = "1" }
        if let focusSeconds { app.launchEnvironment["UI_FOCUS_SECONDS"] = "\(focusSeconds)" }
        if let textSize { app.launchArguments += ["-UIPreferredContentSizeCategoryName", textSize] }
        if dark { app.launchEnvironment["UI_DARK"] = "1" }
        app.launch()
    }

    private func shot(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }

    private func events(_ title: String) -> XCUIElementQuery {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", title + ","))
    }

    private func event(_ title: String) -> XCUIElement { events(title).firstMatch }

    private func allowNotificationsIfAsked() {
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow"]
        if allow.waitForExistence(timeout: 5) { allow.tap() }
    }

    func testScreenshots() {
        for name in ["light", "dark"] {
            launch(sample: true, dark: name == "dark")
            XCTAssertTrue(event("Study block").waitForExistence(timeout: 10))
            XCTAssertEqual(events("Study block").count, 1)
            app.swipeDown()
            sleep(1)
            shot("\(name)-1-day")
            app.buttons["Week"].tap()
            sleep(1)
            XCTAssertEqual(events("Study block").count, 7)
            XCTAssertTrue(event("Reading day").exists)
            shot("\(name)-2-week")
            app.tabBars.buttons["Timer"].tap()
            app.buttons["startButton"].tap()
            allowNotificationsIfAsked()
            sleep(2)
            shot("\(name)-3-timer")
            app.tabBars.buttons["Calendars"].tap()
            sleep(1)
            shot("\(name)-4-calendars")
        }
        launch(sample: true, textSize: "UICTContentSizeCategoryAccessibilityL")
        sleep(1)
        shot("large-text-1-day")
        app.tabBars.buttons["Timer"].tap()
        sleep(1)
        shot("large-text-2-timer")
    }

    func testAddEditDeleteAndKeepAfterRelaunch() {
        let store = UUID().uuidString
        launch(store: store)
        app.buttons["Add event"].tap()
        let title = app.textFields["eventTitle"]
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Save"].isEnabled)
        title.tap()
        title.typeText("Dentist")
        shot("editor")
        app.buttons["Save"].tap()
        XCTAssertTrue(event("Dentist").waitForExistence(timeout: 5))

        app.terminate()
        launch(store: store)
        XCTAssertTrue(event("Dentist").waitForExistence(timeout: 5))
        event("Dentist").tap()
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        title.tap()
        title.typeText(" visit")
        app.buttons["Save"].tap()
        XCTAssertTrue(event("Dentist visit").waitForExistence(timeout: 5))

        event("Dentist visit").tap()
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        app.swipeUp()
        app.buttons["Delete event"].tap()
        app.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(event("Dentist visit").waitForNonExistence(timeout: 5))
    }

    func testTypedSentenceIsPreviewedThenAdded() {
        launch()
        let field = app.textFields["sentenceField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("work every day 9-5pm\n")
        XCTAssertTrue(app.staticTexts["Preview"].waitForExistence(timeout: 5))
        sleep(1)
        shot("sentence-preview")
        app.buttons["Cancel"].tap()
        XCTAssertFalse(event("Work").waitForExistence(timeout: 2))

        app.buttons["Preview"].tap()
        XCTAssertTrue(app.buttons["Add"].waitForExistence(timeout: 5))
        app.buttons["Add"].tap()
        XCTAssertTrue(event("Work").waitForExistence(timeout: 5))
        app.swipeLeft()
        XCTAssertTrue(event("Work").waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Today"].isEnabled)
    }

    func testTimerFinishesAPhaseAndWaits() {
        launch(focusSeconds: 1)
        app.tabBars.buttons["Timer"].tap()
        app.buttons["startButton"].tap()
        allowNotificationsIfAsked()
        XCTAssertTrue(app.staticTexts["Break ready"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["timeLeft"].label, "05:00")
        XCTAssertTrue(app.staticTexts["1 session today"].exists)
        XCTAssertEqual(app.buttons["startButton"].label, "Start")
    }

    func testBadTimerLengthChangesNothing() {
        launch()
        app.tabBars.buttons["Timer"].tap()
        let field = app.textFields["length-FOCUS"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("zz\n")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Use a length'")).firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["timeLeft"].label, "25:00")
    }

    func testLaunchTime() {
        app = XCUIApplication()
        app.launchEnvironment["UI_STORE"] = UUID().uuidString
        measure(metrics: [XCTApplicationLaunchMetric()]) { app.launch() }
    }
}
