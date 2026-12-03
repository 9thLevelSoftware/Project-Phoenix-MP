import Foundation
import HealthKit
import os.log

struct WatchWorkoutMessage: Codable {
    var heartRate: Double?
    var saved: Bool?
    var end: Bool?
}

@MainActor
final class WorkoutManager: NSObject, ObservableObject {
    static let shared = WorkoutManager()

    @Published private(set) var heartRate: Double?
    @Published private(set) var startDate: Date?
    @Published private(set) var isRunning = false
    @Published private(set) var isEnding = false

    private let logger = Logger(subsystem: "com.devil.phoenixproject.watch", category: "Workout")
    private let healthStore = HKHealthStore()
    private var session: HKWorkoutSession?
    private var builder: HKLiveWorkoutBuilder?
    private var pendingConfiguration: HKWorkoutConfiguration?
    private var isFinishing = false

    nonisolated private static let heartRateType = HKQuantityType(.heartRate)
    nonisolated private static let activeEnergyType = HKQuantityType(.activeEnergyBurned)

    func requestAuthorization() async {
        do {
            try await healthStore.requestAuthorization(
                toShare: [HKQuantityType.workoutType(), Self.heartRateType, Self.activeEnergyType],
                read: [Self.heartRateType, Self.activeEnergyType]
            )
        } catch {
            logger.error("HealthKit authorization failed: \(error.localizedDescription)")
        }
    }

    func start(_ configuration: HKWorkoutConfiguration) async {
        if session != nil {
            if isEnding { pendingConfiguration = configuration }
            return
        }
        await requestAuthorization()
        do {
            let session = try HKWorkoutSession(healthStore: healthStore, configuration: configuration)
            let builder = session.associatedWorkoutBuilder()
            builder.dataSource = HKLiveWorkoutDataSource(healthStore: healthStore, workoutConfiguration: configuration)
            session.delegate = self
            builder.delegate = self
            self.session = session
            self.builder = builder
            do {
                try await session.startMirroringToCompanionDevice()
            } catch {
                logger.error("Mirroring to iPhone failed: \(error.localizedDescription)")
            }
            let startDate = Date()
            session.startActivity(with: startDate)
            try await builder.beginCollection(at: startDate)
            self.startDate = startDate
            heartRate = nil
            isRunning = true
            logger.info("Workout session started")
        } catch {
            logger.error("Workout session failed to start: \(error.localizedDescription)")
            session?.end()
            reset()
        }
    }

    func end() {
        guard let session, !isEnding else { return }
        isEnding = true
        logger.info("Ending workout session")
        session.stopActivity(with: .now)
    }

    private func finish(at date: Date) async {
        guard let session, let builder, !isFinishing else { return }
        isFinishing = true
        isEnding = true
        var saved = false
        do {
            try await builder.endCollection(at: date)
            saved = try await builder.finishWorkout() != nil
        } catch {
            logger.error("Workout save failed: \(error.localizedDescription)")
        }
        logger.info("Workout saved: \(saved)")
        await send(WatchWorkoutMessage(saved: saved), over: session)
        session.end()
        reset()
        if let pending = pendingConfiguration {
            pendingConfiguration = nil
            await start(pending)
        }
    }

    private func reset() {
        session = nil
        builder = nil
        startDate = nil
        heartRate = nil
        isRunning = false
        isEnding = false
        isFinishing = false
    }

    private func send(_ message: WatchWorkoutMessage, over session: HKWorkoutSession) async {
        guard let data = try? JSONEncoder().encode(message) else { return }
        do {
            try await session.sendToRemoteWorkoutSession(data: data)
        } catch {
            logger.error("Message to iPhone failed: \(error.localizedDescription)")
        }
    }

    private func didCollect(heartRate bpm: Double) async {
        heartRate = bpm
        logger.debug("Heart rate \(bpm, privacy: .public)")
        guard let session else { return }
        await send(WatchWorkoutMessage(heartRate: bpm), over: session)
    }
}

extension WorkoutManager: HKWorkoutSessionDelegate {
    nonisolated func workoutSession(
        _ workoutSession: HKWorkoutSession,
        didChangeTo toState: HKWorkoutSessionState,
        from fromState: HKWorkoutSessionState,
        date: Date
    ) {
        guard toState == .stopped else { return }
        Task { @MainActor in
            await finish(at: date)
        }
    }

    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: Error) {
        Task { @MainActor in
            logger.error("Workout session failed: \(error.localizedDescription)")
            await finish(at: .now)
        }
    }

    nonisolated func workoutSession(
        _ workoutSession: HKWorkoutSession,
        didReceiveDataFromRemoteWorkoutSession data: [Data]
    ) {
        let endRequested = data.contains { (try? JSONDecoder().decode(WatchWorkoutMessage.self, from: $0))?.end == true }
        guard endRequested else { return }
        Task { @MainActor in
            logger.info("iPhone requested end")
            end()
        }
    }
}

extension WorkoutManager: HKLiveWorkoutBuilderDelegate {
    nonisolated func workoutBuilder(_ workoutBuilder: HKLiveWorkoutBuilder, didCollectDataOf collectedTypes: Set<HKSampleType>) {
        guard collectedTypes.contains(Self.heartRateType),
              let bpm = workoutBuilder.statistics(for: Self.heartRateType)?
                .mostRecentQuantity()?
                .doubleValue(for: .count().unitDivided(by: .minute()))
        else { return }
        Task { @MainActor in
            await didCollect(heartRate: bpm)
        }
    }

    nonisolated func workoutBuilderDidCollectEvent(_ workoutBuilder: HKLiveWorkoutBuilder) {}
}
