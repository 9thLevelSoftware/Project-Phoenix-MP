import SwiftUI

struct WorkoutView: View {
    @ObservedObject var manager: WorkoutManager
    @State private var confirmingEnd = false

    var body: some View {
        if manager.isRunning, let startDate = manager.startDate {
            VStack(spacing: 8) {
                TimelineView(.periodic(from: startDate, by: 1)) { context in
                    Text(Duration.seconds(context.date.timeIntervalSince(startDate)), format: .time(pattern: .hourMinuteSecond))
                        .font(.title2.monospacedDigit())
                }
                Label(manager.heartRate.map { "\(Int($0.rounded()))" } ?? "--", systemImage: "heart.fill")
                    .font(.title.monospacedDigit())
                    .foregroundStyle(.red)
                Button("End", role: .destructive) {
                    confirmingEnd = true
                }
                .disabled(manager.isEnding)
                // Phoenix ends the watch workout with the Phoenix workout; a stray tap must not end it mid-routine.
                .confirmationDialog("End the watch workout?", isPresented: $confirmingEnd) {
                    Button("End Workout", role: .destructive) {
                        manager.endByUser()
                    }
                } message: {
                    Text("Phoenix ends it for you when the workout ends.")
                }
            }
        } else {
            Text("Start a workout in Phoenix on your iPhone.")
                .multilineTextAlignment(.center)
                .task {
                    await manager.requestAuthorization()
                }
        }
    }
}
