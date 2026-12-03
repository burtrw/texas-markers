import AppIntents
import SwiftUI

@main
struct TexasMarkersApp: App {
    @StateObject private var tracker = MarkerTracker.shared

    var body: some Scene {
        WindowGroup {
            ContentView().environmentObject(tracker)
        }
    }
}

/// "Start Texas Markers" in the Shortcuts app and Siri. iOS won't let an app start itself when
/// the car connects, but a Shortcuts automation ("When CarPlay connects" or "When Bluetooth
/// connects to …") can run this.
struct StartDriveIntent: AppIntent {
    static var title: LocalizedStringResource = "Start Texas Markers"
    static var description = IntentDescription("Starts reading Texas historical markers aloud as you drive.")
    // GPS has to be started with the app in front; it keeps going after you switch away.
    static var openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        MarkerTracker.shared.start()
        return .result()
    }
}

struct TexasMarkersShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StartDriveIntent(),
            phrases: ["Start \(.applicationName)"],
            shortTitle: "Start drive mode",
            systemImageName: "car"
        )
    }
}
