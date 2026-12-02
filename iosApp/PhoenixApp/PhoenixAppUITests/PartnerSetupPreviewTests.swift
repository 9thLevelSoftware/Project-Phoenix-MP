import XCTest

final class PartnerSetupPreviewTests: XCTestCase {
    private let entry = "Internal partner setup preview"
    private let app = XCUIApplication(bundleIdentifier: "com.devil.phoenixproject.projectphoenix")

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testDefaultLaunchOmitsPartnerEntry() {
        launch()
        // The optional entry sits between the launch pad and Recent Activity in a lazy list.
        let recent = element("Recent Activity")
        for _ in 0..<8 {
            XCTAssertFalse(element(entry).exists)
            if recent.isHittable { break }
            app.swipeUp(velocity: .slow)
        }
        XCTAssertTrue(recent.isHittable, "Did not traverse the Home section containing the optional entry")
    }

    func testDisconnectedGuestPreview() {
        launch(arguments: ["--partnerSetupEnabled"])
        let homeEntry = reveal(entry)
        capture("00-partner-home-entry")
        homeEntry.tap()
        XCTAssertTrue(element("Partner setup preview").waitForExistence(timeout: 10))
        let review = element("Review setup")
        XCTAssertTrue(review.exists)
        XCTAssertFalse(review.isEnabled)
        capture("01-partner-setup")

        reveal("Guest").tap()
        let privacy = "Guest sets and heart-rate data are not saved or shared."
        _ = reveal(privacy)
        reveal("Manual selection").tap()
        reveal("Participant B: Guest").tap()
        capture("02-partner-selections")
        XCTAssertTrue(review.isEnabled && review.isHittable)
        review.tap()

        XCTAssertTrue(element("Edit setup").waitForExistence(timeout: 10))
        _ = reveal("Review turns")
        _ = reveal("Machine state unknown")
        _ = reveal("Live partner sets are unavailable. This preview does not send settings to the trainer. The app’s Connect control is not a readiness check.")
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "App connection: ")).firstMatch.exists)
        capture("03-partner-disconnected-review")
        _ = reveal("Strap owner: Participant B: Guest · No readings collected")
        _ = reveal("Manual selection")
        reveal("Review Guest").tap()
        // Changing participants keeps the current scroll position.
        for _ in 0..<8 where !element("Review turns").isHittable { app.swipeDown(velocity: .slow) }
        _ = reveal("Participant B: Guest")
        _ = reveal(privacy)
        capture("04-partner-guest-review")
        reveal("Leave preview").tap()
        reveal(entry).tap()
        XCTAssertTrue(element("Partner setup preview").waitForExistence(timeout: 10))
        XCTAssertTrue(review.exists)
        XCTAssertFalse(review.isEnabled, "Leaving the preview must discard the guest draft")
    }

    private func launch(arguments: [String] = []) {
        app.launchArguments = arguments
        app.launch()
        XCTAssertTrue(element("Open Just Lift").waitForExistence(timeout: 60), "Expected the actual Home screen")
    }

    private func element(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func reveal(_ label: String, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        let item = element(label)
        for _ in 0..<8 where !item.isHittable { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(item.isHittable, "Missing visible control: \(label)", file: file, line: line)
        return item
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
