import XCTest

final class AppUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(sample: Bool = false, focusSeconds: Int? = nil, store: String = UUID().uuidString,
                        textSize: String? = nil, theme: String? = nil, aiReply: String? = nil, keepSettings: Bool = false) {
        app = XCUIApplication()
        app.launchEnvironment["UI_STORE"] = store
        if sample { app.launchEnvironment["UI_SAMPLE"] = "1" }
        if let focusSeconds { app.launchEnvironment["UI_FOCUS_SECONDS"] = "\(focusSeconds)" }
        if let textSize { app.launchArguments += ["-UIPreferredContentSizeCategoryName", textSize] }
        if let theme { app.launchArguments += ["-theme", theme] }
        if let aiReply { app.launchEnvironment["UI_AI_REPLY"] = aiReply }
        if keepSettings { app.launchEnvironment["UI_KEEP_SETTINGS"] = "1" }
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
        for name in ["light", "dim", "dark"] {
            launch(sample: true, theme: name.capitalized)
            XCTAssertTrue(event("Study block").waitForExistence(timeout: 10))
            XCTAssertEqual(events("Study block").count, 1)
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
            app.tabBars.buttons["Settings"].tap()
            sleep(1)
            shot("\(name)-4-settings")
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

    /// Average brightness from 0 to 255 of the empty strip beside the page title.
    private func brightness() -> Int {
        let image = XCUIScreen.main.screenshot().image.cgImage!
        let strip = image.cropping(to: CGRect(x: image.width * 7 / 10, y: image.height * 14 / 100, width: 40, height: 40))!
        var pixel = [UInt8](repeating: 0, count: 4)
        let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        context.draw(strip, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return (Int(pixel[0]) + Int(pixel[1]) + Int(pixel[2])) / 3
    }

    func testColorModesSwitchAndAreRemembered() {
        launch()
        app.tabBars.buttons["Settings"].tap()
        var seen: [String: Int] = [:]
        for name in ["Light", "Dark", "Dim"] {
            app.buttons[name].tap()
            sleep(1)
            seen[name] = brightness()
        }
        XCTAssertGreaterThan(seen["Light"]!, 220)
        XCTAssertLessThan(seen["Dark"]!, 8)
        XCTAssertTrue((20...70).contains(seen["Dim"]!), "\(seen)")
        app.terminate()
        launch(keepSettings: true)
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.buttons["Dim"].isSelected)
        XCTAssertEqual(brightness(), seen["Dim"]!, accuracy: 3)
    }

    func testHoldingAnEventChangesItsColor() {
        launch(sample: true)
        let study = event("Study block")
        XCTAssertTrue(study.waitForExistence(timeout: 10))
        XCTAssertEqual(study.value as? String, "Amber")
        study.press(forDuration: 1)
        XCTAssertTrue(app.buttons["Color"].waitForExistence(timeout: 5))
        sleep(1)
        shot("hold-event")
        app.buttons["Color"].tap()
        XCTAssertTrue(app.buttons["Red"].waitForExistence(timeout: 5))
        sleep(1)
        shot("hold-event-colors")
        app.buttons["Red"].tap()
        expectation(for: NSPredicate(format: "value == 'Red'"), evaluatedWith: study)
        waitForExpectations(timeout: 5)

        study.press(forDuration: 1)
        app.buttons["Delete"].tap()
        let confirm = app.buttons.matching(identifier: "Delete").firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        sleep(1)
        confirm.tap()
        XCTAssertTrue(study.waitForNonExistence(timeout: 5))
    }

    func testHoldingAnEmptySlotOpensQuickAdd() {
        launch()
        XCTAssertTrue(app.textFields["sentenceField"].waitForExistence(timeout: 10))
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.5)).press(forDuration: 1)
        XCTAssertTrue(app.staticTexts["Quick add"].waitForExistence(timeout: 5))
        app.textFields["eventTitle"].typeText("Lunch")
        app.buttons["Pink"].tap()
        shot("quick-add")
        app.buttons["Save"].tap()
        XCTAssertTrue(event("Lunch").waitForExistence(timeout: 5))
        XCTAssertEqual(event("Lunch").value as? String, "Pink")
    }

    func testAiKeyIsSavedUsedAndRemoved() {
        let schedule = #"{\"events\":[{\"title\":\"Pottery\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}]}"#
        launch(aiReply: #"{"candidates":[{"content":{"parts":[{"text":""# + schedule + #""}]}}]}"#)
        app.tabBars.buttons["Settings"].tap()
        app.staticTexts["AI assistant"].tap()
        XCTAssertTrue(app.buttons["aiService"].waitForExistence(timeout: 5))
        app.buttons["aiService"].tap()
        app.buttons["Gemini"].tap()
        let key = app.secureTextFields["aiKey"]
        XCTAssertTrue(key.waitForExistence(timeout: 5))
        key.tap()
        key.typeText("fake-key\n")
        XCTAssertTrue(app.buttons["Remove key"].waitForExistence(timeout: 5))
        shot("ai-settings")

        app.tabBars.buttons["Calendar"].tap()
        let field = app.textFields["sentenceField"]
        field.tap()
        field.typeText("something creative in the morning\n")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Read by Gemini'")).firstMatch.waitForExistence(timeout: 5))
        shot("ai-preview")
        app.buttons["Add"].tap()
        XCTAssertTrue(event("Pottery").waitForExistence(timeout: 5))

        app.tabBars.buttons["Settings"].tap()
        app.buttons["Remove key"].tap()
        XCTAssertTrue(key.waitForExistence(timeout: 5))
    }

    func testLaunchTime() {
        app = XCUIApplication()
        app.launchEnvironment["UI_STORE"] = UUID().uuidString
        measure(metrics: [XCTApplicationLaunchMetric()]) { app.launch() }
    }
}
