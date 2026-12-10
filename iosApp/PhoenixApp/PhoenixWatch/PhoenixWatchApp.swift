import HealthKit
import SwiftUI
import WatchKit

@main
struct PhoenixWatchApp: App {
    @WKApplicationDelegateAdaptor private var appDelegate: WatchAppDelegate

    var body: some Scene {
        WindowGroup {
            WorkoutView(manager: .shared)
            #if DEBUG
                .onAppear { WorkoutManager.shared.showPreviewIfRequested() }
            #endif
        }
    }
}

final class WatchAppDelegate: NSObject, WKApplicationDelegate {
    func handle(_ workoutConfiguration: HKWorkoutConfiguration) {
        Task { @MainActor in
            await WorkoutManager.shared.start(workoutConfiguration)
        }
    }

    /// watchOS relaunches the app while its workout session is still active, for example after a crash.
    func handleActiveWorkoutRecovery() {
        Task { @MainActor in
            WorkoutManager.shared.recover()
        }
    }
}
