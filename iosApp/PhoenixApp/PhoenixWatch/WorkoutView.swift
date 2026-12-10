import SwiftUI

struct WorkoutView: View {
    @ObservedObject var manager: WorkoutManager
    @State private var confirmingEnd = false

    var body: some View {
        if manager.isRunning, let startDate = manager.startDate {
            TabView {
                SetProgressView(
                    progress: manager.setProgress,
                    recoveryStartedAt: manager.recoveryStartedAt,
                    heartRate: manager.heartRate,
                    startDate: manager.phoenixStartDate ?? startDate
                )
                controls
            }
            .tabViewStyle(.verticalPage)
        } else {
            Text("Start a workout in Phoenix on your iPhone.")
                .multilineTextAlignment(.center)
                .task {
                    await manager.requestAuthorization()
                }
        }
    }

    private var controls: some View {
        VStack(spacing: 8) {
            Text("Phoenix ends the watch workout with the Phoenix workout.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button("End", role: .destructive) {
                confirmingEnd = true
            }
            .disabled(manager.isEnding)
            // A stray tap must not end the watch workout mid-routine.
            .confirmationDialog("End the watch workout?", isPresented: $confirmingEnd) {
                Button("End Workout", role: .destructive) {
                    manager.endByUser()
                }
            } message: {
                Text("Phoenix ends it for you when the workout ends.")
            }
        }
    }
}

/// One glanceable screen: what the set is, one big number (reps or a countdown), then load, heart rate and time.
struct SetProgressView: View {
    let progress: WatchSetProgress?
    let recoveryStartedAt: Date?
    let heartRate: Double?
    let startDate: Date

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(.headline)
                .foregroundStyle(titleColor)
                .lineLimit(2)
                .minimumScaleFactor(0.7)
            if let detail {
                Text(detail)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            Spacer(minLength: 0)
            hero
                .frame(maxWidth: .infinity, alignment: .leading)
            Spacer(minLength: 0)
            if let caption {
                Text(caption)
                    .font(.footnote)
                    .lineLimit(3)
                    .minimumScaleFactor(0.7)
            }
            footer
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var phase: WatchSetProgress.Phase {
        if recoveryStartedAt != nil { return .complete }
        return progress?.knownPhase ?? .idle
    }

    private var title: String {
        switch phase {
        case .idle: return "Phoenix"
        case .rest: return "Rest"
        case .complete: return recoveryStartedAt == nil ? "Workout complete" : "Recovery"
        case .ready, .lifting, .done: return progress?.exercise ?? "Just Lift"
        }
    }

    private var titleColor: Color {
        switch phase {
        case .rest: return .green
        case .complete: return .yellow
        default: return .primary
        }
    }

    /// "Set 2 of 3 · Ex 2/5"; during a rest it describes the next set below the countdown instead.
    private var detail: String? {
        guard let progress, phase != .rest, phase != .complete else { return nil }
        let parts = [progress.setLine, progress.exerciseLine].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    @ViewBuilder
    private var hero: some View {
        if let recoveryStartedAt {
            // Counts up: heart-rate recovery is read at 1 and 2 minutes after the last set.
            timer(from: recoveryStartedAt, color: .yellow)
        } else if let progress {
            switch phase {
            case .rest:
                countdownOrPaused(progress, color: .green)
            case .lifting:
                if progress.endsAtMs != nil || progress.pausedRemainingS != nil {
                    countdownOrPaused(progress, color: .primary)
                } else if let warmupTarget = progress.warmupTarget {
                    count(progress.warmupReps ?? 0, of: warmupTarget, color: .orange)
                } else {
                    count(progress.reps ?? 0, of: progress.targetReps, color: .primary)
                }
            case .done:
                count(progress.reps ?? 0, of: progress.targetReps, color: .secondary)
            case .ready:
                big(progress.targetLine ?? "Ready", color: .primary)
            case .idle, .complete:
                elapsed
            }
        } else {
            elapsed
        }
    }

    /// Under the big number: the next set during a rest, otherwise what the number means and the load.
    private var caption: String? {
        guard recoveryStartedAt == nil, let progress else { return nil }
        var lines: [String?]
        switch phase {
        case .rest:
            guard let exercise = progress.exercise else { return "Last set done" }
            let set = [progress.setLine, progress.targetLine].compactMap { $0 }.joined(separator: " · ")
            lines = ["Next: \(exercise)", set.isEmpty ? nil : set, progress.load]
        case .lifting:
            let note: String?
            if progress.pausedRemainingS != nil {
                note = "Paused"
            } else if progress.warmupTarget != nil {
                note = "Warm-up reps"
            } else if progress.endsAtMs != nil, let reps = progress.reps, reps > 0 {
                note = "\(reps) reps"
            } else {
                note = nil
            }
            lines = [[note, progress.load].compactMap { $0 }.joined(separator: " · ")]
        case .done:
            lines = ["Set done"]
        case .ready:
            lines = [progress.load]
        case .idle, .complete:
            return nil
        }
        let text = lines.compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: "\n")
        return text.isEmpty ? nil : text
    }

    private var footer: some View {
        HStack(alignment: .firstTextBaseline) {
            Label(heartRate.map { "\(Int($0.rounded()))" } ?? "--", systemImage: "heart.fill")
                .foregroundStyle(.red)
                .font(.title3.monospacedDigit())
            Spacer(minLength: 4)
            if !showsElapsedInHero {
                Text(startDate, style: .timer)
                    .font(.footnote.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var showsElapsedInHero: Bool {
        recoveryStartedAt == nil && (progress == nil || phase == .idle || phase == .complete)
    }

    private var elapsed: some View {
        timer(from: startDate, color: .primary)
    }

    private func timer(from start: Date, color: Color) -> some View {
        Text(start, style: .timer)
            .font(.system(size: 48, weight: .semibold, design: .rounded).monospacedDigit())
            .foregroundStyle(color)
            .minimumScaleFactor(0.5)
            .lineLimit(1)
    }

    private func big(_ text: String, color: Color) -> some View {
        Text(text)
            .font(.system(size: 44, weight: .semibold, design: .rounded).monospacedDigit())
            .foregroundStyle(color)
            .minimumScaleFactor(0.5)
            .lineLimit(1)
    }

    private func count(_ value: Int, of target: Int?, color: Color) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 2) {
            Text("\(value)")
                .font(.system(size: 64, weight: .bold, design: .rounded).monospacedDigit())
                .foregroundStyle(color)
            if let target {
                Text("/\(target)")
                    .font(.system(size: 28, weight: .semibold, design: .rounded).monospacedDigit())
                    .foregroundStyle(.secondary)
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.5)
    }

    @ViewBuilder
    private func countdownOrPaused(_ progress: WatchSetProgress, color: Color) -> some View {
        if let endsAt = progress.endsAt {
            countdown(to: endsAt, color: color)
        } else if let paused = progress.pausedRemainingS {
            big(WatchSetProgress.clock(seconds: paused), color: .secondary)
        }
    }

    private func countdown(to end: Date, color: Color) -> some View {
        Text(timerInterval: Date.now...max(end, .now), countsDown: true)
            .font(.system(size: 56, weight: .bold, design: .rounded).monospacedDigit())
            .foregroundStyle(color)
            .minimumScaleFactor(0.5)
            .lineLimit(1)
    }
}
