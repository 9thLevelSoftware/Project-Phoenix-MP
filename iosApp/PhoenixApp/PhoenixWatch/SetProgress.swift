import Foundation
import WatchKit

/// The set in focus on the iPhone: the current set, or the next one during a rest.
/// Matches `WatchSetProgress` in the iOS app. Phoenix only adds fields; a new `v` means this watch cannot read it.
struct WatchSetProgress: Codable, Equatable {
    static let supportedVersion = 1

    enum Phase: String {
        case idle, ready, lifting, done, rest, complete
    }

    var v: Int
    var phase: String
    var exercise: String?
    var exerciseNumber: Int?
    var exerciseCount: Int?
    var setNumber: Int?
    var setCount: Int?
    /// `setNumber` of `setCount` counts the warm-up sets before the working sets.
    var warmupSet: Bool?
    var targetReps: Int?
    var amrap: Bool?
    /// Length of a timed set, in seconds.
    var durationS: Int?
    var reps: Int?
    /// While the machine's warm-up reps run.
    var warmupReps: Int?
    var warmupTarget: Int?
    /// Formatted by Phoenix in the user's unit, e.g. "45 lb/cable" or "Echo Harder".
    var load: String?
    /// A running countdown (rest, or a timed set) ends then (epoch ms); a paused one has `pausedRemainingS` left.
    var endsAtMs: Int64?
    var pausedRemainingS: Int?

    var isSupported: Bool { v == Self.supportedVersion }

    /// Unknown phases from a newer Phoenix read as idle.
    var knownPhase: Phase { Phase(rawValue: phase) ?? .idle }

    var endsAt: Date? { endsAtMs.map(Date.init(epochMs:)) }

    /// "Set 2 of 3" or "Warm-up 1 of 2".
    var setLine: String? {
        guard let setNumber else { return nil }
        let name = warmupSet == true ? "Warm-up" : "Set"
        guard let setCount, setCount > 0 else { return "\(name) \(setNumber)" }
        return "\(name) \(setNumber) of \(setCount)"
    }

    /// "Ex 2/5".
    var exerciseLine: String? {
        guard let exerciseNumber, let exerciseCount, exerciseCount > 1 else { return nil }
        return "Ex \(exerciseNumber)/\(exerciseCount)"
    }

    /// The set's goal: "10 reps", "AMRAP" or "3:00".
    var targetLine: String? {
        if let durationS { return Self.clock(seconds: durationS) }
        if amrap == true { return "AMRAP" }
        return targetReps.map { "\($0) reps" }
    }

    static func clock(seconds: Int) -> String {
        String(format: "%d:%02d", seconds / 60, seconds % 60)
    }
}

/// Taps the wrist when a countdown on screen runs out: rest is over, or a timed set is done.
/// A rest skipped early on the iPhone is silent. When the iPhone moves on (a new phase) within
/// `lateEndWindow` of the watch's own deadline, the countdown ran out on the iPhone first, so it still taps.
@MainActor
final class CountdownCue {
    private struct Countdown: Equatable {
        let phase: WatchSetProgress.Phase
        let endsAt: Date

        func isSame(as other: Countdown) -> Bool {
            phase == other.phase && abs(endsAt.timeIntervalSince(other.endsAt)) < 1.5
        }

        var haptic: WKHapticType { phase == .rest ? .notification : .stop }
    }

    /// A countdown replaced this close to its end ran out on the iPhone first.
    private static let lateEndWindow: TimeInterval = 2

    private var countdown: Countdown?
    /// The countdown that already tapped; a resent snapshot of it must not tap again.
    private var fired: Countdown?
    private var task: Task<Void, Never>?

    func follow(_ progress: WatchSetProgress) {
        let next = progress.endsAt.flatMap { endsAt -> Countdown? in
            let phase = progress.knownPhase
            guard phase == .rest || phase == .lifting else { return nil }
            return Countdown(phase: phase, endsAt: endsAt)
        }
        if let countdown, let next, countdown.isSame(as: next) { return }
        if let countdown, progress.knownPhase != countdown.phase, countdown.endsAt.timeIntervalSinceNow < Self.lateEndWindow {
            play(countdown)
        }
        cancel()
        guard let next, next.endsAt.timeIntervalSinceNow > -1, !(fired.map { next.isSame(as: $0) } ?? false) else { return }
        countdown = next
        task = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(0, next.endsAt.timeIntervalSinceNow)))
            guard !Task.isCancelled, let self else { return }
            self.play(next)
            self.countdown = nil
            self.task = nil
        }
    }

    private func play(_ countdown: Countdown) {
        fired = countdown
        WKInterfaceDevice.current().play(countdown.haptic)
    }

    func cancel() {
        task?.cancel()
        task = nil
        countdown = nil
    }
}

#if DEBUG
extension WatchSetProgress {
    struct Preview {
        var progress: WatchSetProgress?
        var recoveryStartedAt: Date?
        var heartRate: Double
        var elapsed: TimeInterval
    }

    /// Sample screens for simulator screenshots: lifting, warmup, timed, ready, rest, done, recovery, legacy.
    static func preview(_ name: String) -> Preview? {
        let now = Date.now
        func ms(_ offset: TimeInterval) -> Int64 { now.addingTimeInterval(offset).epochMs }
        let deadlift = WatchSetProgress(
            v: 1, phase: "lifting", exercise: "Barbell Deadlift", exerciseNumber: 2, exerciseCount: 5,
            setNumber: 2, setCount: 3, targetReps: 8, reps: 5, load: "135 lb/cable"
        )
        switch name {
        case "lifting":
            return Preview(progress: deadlift, heartRate: 142, elapsed: 754)
        case "warmup":
            var p = deadlift
            p.reps = 0
            p.warmupReps = 2
            p.warmupTarget = 3
            return Preview(progress: p, heartRate: 121, elapsed: 742)
        case "timed":
            let p = WatchSetProgress(
                v: 1, phase: "lifting", exercise: "Rope Jumping", exerciseNumber: 1, exerciseCount: 5,
                setNumber: 1, setCount: 1, durationS: 180, load: "Bodyweight", endsAtMs: ms(161)
            )
            return Preview(progress: p, heartRate: 156, elapsed: 19)
        case "ready":
            let p = WatchSetProgress(
                v: 1, phase: "ready", exercise: "Front Barbell Squat", exerciseNumber: 3, exerciseCount: 5,
                setNumber: 1, setCount: 3, targetReps: 10, load: "Echo Harder"
            )
            return Preview(progress: p, heartRate: 104, elapsed: 1_310)
        case "rest":
            let p = WatchSetProgress(
                v: 1, phase: "rest", exercise: "Front Barbell Squat", exerciseNumber: 3, exerciseCount: 5,
                setNumber: 1, setCount: 3, targetReps: 10, load: "95 lb/cable", endsAtMs: ms(84)
            )
            return Preview(progress: p, heartRate: 128, elapsed: 1_204)
        case "done":
            var p = deadlift
            p.phase = "done"
            p.reps = 8
            return Preview(progress: p, heartRate: 151, elapsed: 790)
        case "recovery":
            return Preview(
                progress: WatchSetProgress(v: 1, phase: "complete"),
                recoveryStartedAt: now.addingTimeInterval(-48), heartRate: 112, elapsed: 2_890
            )
        case "legacy":
            return Preview(progress: nil, heartRate: 97, elapsed: 431)
        default:
            return nil
        }
    }
}
#endif
