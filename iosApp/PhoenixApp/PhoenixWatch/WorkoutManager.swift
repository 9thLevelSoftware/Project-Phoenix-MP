import Foundation
import HealthKit
import os.log

/// One JSON message on the mirrored session; matches `WatchWorkoutMessage` in the iOS app.
struct WatchWorkoutMessage: Codable {
    /// The Phoenix workout the message belongs to. Every message carries it.
    var workoutId: Int64?
    /// Watch → iPhone: recording began, then heart-rate samples and when they were measured.
    var started: Bool?
    var heartRate: Double?
    var timeMs: Int64?
    /// iPhone → watch: end the workout.
    var end: Bool?
    /// Watch → iPhone, with `started`: the raw lap length the watch was launched with.
    var lapLength: Double?
    /// Watch → iPhone: a failure on the watch, for Phoenix's connection log.
    var watchError: String?
    /// iPhone → watch: the workout is recording its recovery; end it at this time (epoch ms) if no `end` came.
    var endAtMs: Int64?
}

/// The Phoenix workout id Phoenix put in the launch configuration's `lapLength`: a whole number from 1
/// to 2^24 - 1, or nil.
func phoenixWorkoutId(fromLapLength lapLength: HKQuantity?) -> Int64? {
    guard let meters = lapLength?.doubleValue(for: .meter()), meters >= 1, meters < 16_777_216 else { return nil }
    return Int64(exactly: meters)
}

@MainActor
final class WorkoutManager: NSObject, ObservableObject {
    static let shared = WorkoutManager()

    /// A workout Phoenix never ended (iPhone killed or out of range, `end` lost) stops after this long.
    static let maximumDuration: TimeInterval = 3 * 60 * 60

    private static let workoutIdKey = "PhoenixWorkoutId"

    /// Waits between attempts to mirror to the iPhone: four attempts over about 30 s.
    private static let mirroringRetryDelays: [Int] = [3, 7, 20]

    @Published private(set) var heartRate: Double?
    @Published private(set) var startDate: Date?
    @Published private(set) var isRunning = false
    @Published private(set) var isEnding = false

    private let logger = Logger(subsystem: "com.devil.phoenixproject.watch", category: "Workout")
    private let healthStore = HKHealthStore()
    /// The Phoenix workout being started or recorded.
    private var workoutId: Int64?
    private var session: HKWorkoutSession?
    private var builder: HKLiveWorkoutBuilder?
    private var isStarting = false
    /// Set when the workout must stop while it is still starting; startup checks it after every await.
    private var stopRequested = false
    private var isFinishing = false
    /// The next Phoenix workout, launched while the current one was still running.
    private var pendingWorkoutId: Int64?
    private var durationCap: Task<Void, Never>?
    /// Ends a recovering workout at the time Phoenix sent, in case Phoenix is suspended and its `end` never comes.
    private var recoveryEnd: Task<Void, Never>?
    /// Recovered sessions being saved while another workout runs, each waiting for its stop to take effect.
    private var stopWaiters: [ObjectIdentifier: CheckedContinuation<Date, Never>] = [:]
    /// The raw lap length of the current launch, reported to Phoenix with `started`.
    private var launchLapLength: Double?
    /// Failures not yet sent to the iPhone, with the workout each belongs to; sent once a session is mirrored.
    private var pendingReports: [(workoutId: Int64?, message: String)] = []

    nonisolated private static let heartRateType = HKQuantityType(.heartRate)
    nonisolated private static let activeEnergyType = HKQuantityType(.activeEnergyBurned)

    func requestAuthorization() async {
        do {
            try await healthStore.requestAuthorization(
                toShare: [HKQuantityType.workoutType(), Self.heartRateType, Self.activeEnergyType],
                read: [Self.heartRateType, Self.activeEnergyType]
            )
        } catch {
            report("HealthKit authorization failed: \(error.localizedDescription)")
        }
        if healthStore.authorizationStatus(for: HKQuantityType.workoutType()) == .sharingDenied {
            report("Health access to save workouts is off for Phoenix on the watch")
        }
    }

    /// Logs a failure and keeps it for Phoenix's connection log until the session is mirrored.
    private func report(_ message: String) {
        logger.error("\(message)")
        pendingReports.append((workoutId, message))
        if pendingReports.count > 8 { pendingReports.removeFirst() }
    }

    /// Sends every kept failure to Phoenix over the mirrored [session], without suspending the caller.
    private func flushReports(over session: HKWorkoutSession) {
        let reports = pendingReports
        pendingReports = []
        Task {
            for report in reports {
                await send(WatchWorkoutMessage(workoutId: report.workoutId, watchError: report.message), over: session)
            }
        }
    }

    /// Phoenix launches the watch app once per workout, with that workout's id in `lapLength`.
    /// A launch for another workout while one runs ends the current one, then starts the new one.
    func start(_ configuration: HKWorkoutConfiguration) async {
        guard let id = phoenixWorkoutId(fromLapLength: configuration.lapLength) else {
            logger.error("Launched without a Phoenix workout id; not starting")
            return
        }
        logger.info("Launched for Phoenix workout \(id)")
        if id == workoutId, isRunning, let session {
            // Phoenix launched again for the same workout (Connect watch): announce it again.
            logger.info("Already recording Phoenix workout \(id); announcing it again")
            return await send(WatchWorkoutMessage(workoutId: id, started: true, lapLength: launchLapLength), over: session)
        }
        if id == workoutId || id == pendingWorkoutId { return }
        launchLapLength = configuration.lapLength?.doubleValue(for: .meter())
        if isStarting || session != nil {
            pendingWorkoutId = id
            end()
            return
        }
        await run(id)
    }

    /// Ends the workout: it stops and saves once recording, or is abandoned while still starting.
    func end() {
        if isStarting {
            stopRequested = true
            return
        }
        guard let session, !isEnding else { return }
        isEnding = true
        logger.info("Ending workout session")
        if session.state == .running || session.state == .paused {
            session.stopActivity(with: .now)
        } else {
            // stopActivity only leaves running or paused (for example, the session failed while starting),
            // so no .stopped callback would follow: finish now, or isEnding would never clear.
            Task { await finish(session, at: .now) }
        }
    }

    /// watchOS relaunched the app during a workout (for example after a crash). Recover it so it still saves.
    func recover() {
        healthStore.recoverActiveWorkoutSession { session, error in
            Task { @MainActor in
                guard let session else {
                    if let error { self.logger.error("Workout recovery failed: \(error.localizedDescription)") }
                    return
                }
                await self.adopt(recovered: session)
            }
        }
    }

    private func run(_ id: Int64) async {
        workoutId = id
        isStarting = true
        stopRequested = false
        await requestAuthorization()
        if stopRequested { return await abandonStart() }

        let configuration = HKWorkoutConfiguration()
        configuration.activityType = .traditionalStrengthTraining
        configuration.locationType = .indoor
        let session: HKWorkoutSession
        do {
            session = try HKWorkoutSession(healthStore: healthStore, configuration: configuration)
        } catch {
            report("Workout session failed to start: \(error.localizedDescription)")
            return await abandonStart()
        }
        let builder = session.associatedWorkoutBuilder()
        builder.dataSource = HKLiveWorkoutDataSource(healthStore: healthStore, workoutConfiguration: configuration)
        session.delegate = self
        builder.delegate = self
        self.session = session
        self.builder = builder
        let mirrored = await mirrorToPhone(session, while: { !self.stopRequested && self.session === session })
        // Collection has not begun, so nothing would be saved: discard.
        if stopRequested { return await abandonStart() }
        if !mirrored {
            // Without mirroring Phoenix can never end this workout, and nothing was lifted under it yet.
            logger.error("Could not mirror to iPhone; not recording Phoenix workout \(id)")
            return await abandonStart()
        }
        flushReports(over: session)

        let startDate = Date()
        session.startActivity(with: startDate)
        do {
            try await builder.beginCollection(at: startDate)
        } catch {
            report("Workout collection failed to start: \(error.localizedDescription)")
            flushReports(over: session)
            return await abandonStart()
        }
        isStarting = false
        UserDefaults.standard.set(NSNumber(value: id), forKey: Self.workoutIdKey)
        becomeRunning(session, startedAt: startDate)
        logger.info("Workout session started for Phoenix workout \(id)")
        if stopRequested {
            // Stopped while starting, but recording: end cleanly so it saves.
            end()
        }
        await send(WatchWorkoutMessage(workoutId: id, started: true, lapLength: launchLapLength), over: session)
    }

    private func adopt(recovered session: HKWorkoutSession) async {
        guard !isStarting, self.session == nil else {
            // A newer Phoenix workout is starting or running. The recovered one recorded real data: save it.
            logger.info("Recovered a workout while another is active; saving it")
            await save(detached: session)
            return
        }
        let builder = session.associatedWorkoutBuilder()
        if builder.dataSource == nil {
            builder.dataSource = HKLiveWorkoutDataSource(healthStore: healthStore, workoutConfiguration: session.workoutConfiguration)
        }
        session.delegate = self
        builder.delegate = self
        self.session = session
        self.builder = builder
        workoutId = (UserDefaults.standard.object(forKey: Self.workoutIdKey) as? NSNumber)?.int64Value
        becomeRunning(session, startedAt: builder.startDate ?? session.startDate ?? .now)
        logger.info("Recovered workout session")
        if session.state == .stopped {
            // It crashed while ending: finish saving it now, because no further state change will come.
            return await finish(session, at: .now)
        }
        // If mirroring cannot resume, the workout keeps recording: it holds data from before the crash, and
        // the End button, the next Phoenix launch, or the 3 h cap still end and save it.
        guard await mirrorToPhone(session, while: { self.session === session && !self.isEnding }) else { return }
        // Tells Phoenix which workout this is; it ends the workout if it already finished it.
        await send(WatchWorkoutMessage(workoutId: workoutId, started: true), over: session)
    }

    /// Mirrors [session] to the iPhone, retrying for about 30 s while `shouldContinue` holds.
    private func mirrorToPhone(_ session: HKWorkoutSession, while shouldContinue: () -> Bool) async -> Bool {
        var attempt = 0
        while true {
            do {
                try await session.startMirroringToCompanionDevice()
                return true
            } catch {
                report("Mirroring to iPhone failed (attempt \(attempt + 1)): \(error.localizedDescription)")
            }
            guard attempt < Self.mirroringRetryDelays.count else { return false }
            // Wait in short steps so a stop request is honoured promptly.
            for _ in 0..<(Self.mirroringRetryDelays[attempt] * 4) {
                guard shouldContinue() else { return false }
                try? await Task.sleep(for: .milliseconds(250))
            }
            guard shouldContinue() else { return false }
            attempt += 1
        }
    }

    /// Ends and saves a recovered workout that is not the current one. It is never discarded.
    private func save(detached session: HKWorkoutSession) async {
        let builder = session.associatedWorkoutBuilder()
        let stopAt = Date()
        var date = stopAt
        if session.state == .running || session.state == .paused {
            // Apple's sequence: stop the activity, wait for .stopped, then end collection, finish, end the session.
            session.delegate = self
            date = await withCheckedContinuation { continuation in
                stopWaiters[ObjectIdentifier(session)] = continuation
                session.stopActivity(with: stopAt)
            }
        }
        var saved = false
        do {
            try await builder.endCollection(at: date)
            saved = try await builder.finishWorkout() != nil
        } catch {
            logger.error("Recovered workout save failed: \(error.localizedDescription)")
        }
        logger.info("Recovered workout saved: \(saved)")
        session.end()
    }

    private func becomeRunning(_ session: HKWorkoutSession, startedAt start: Date) {
        startDate = start
        heartRate = nil
        isRunning = true
        let remaining = max(0, Self.maximumDuration - Date().timeIntervalSince(start))
        durationCap?.cancel()
        durationCap = Task { [weak self] in
            try? await Task.sleep(for: .seconds(remaining))
            guard !Task.isCancelled, let self, self.session === session else { return }
            self.logger.info("Workout reached the 3 hour limit; ending")
            self.end()
        }
    }

    private func abandonStart() async {
        logger.info("Start of Phoenix workout \(self.workoutId ?? 0) abandoned before recording")
        // A session that never started cannot end; it is simply released.
        if let session, session.state != .notStarted { session.end() }
        reset()
        await startPending()
    }

    private func finish(_ session: HKWorkoutSession, at date: Date) async {
        guard session === self.session, !isStarting, let builder, !isFinishing else { return }
        isFinishing = true
        isEnding = true
        var saved = false
        do {
            try await builder.endCollection(at: date)
            saved = try await builder.finishWorkout() != nil
        } catch {
            report("Workout save failed: \(error.localizedDescription)")
            flushReports(over: session)
        }
        logger.info("Workout \(self.workoutId ?? 0) saved: \(saved)")
        session.end()
        reset()
        await startPending()
    }

    private func startPending() async {
        guard let id = pendingWorkoutId else { return }
        pendingWorkoutId = nil
        await run(id)
    }

    private func reset() {
        durationCap?.cancel()
        durationCap = nil
        recoveryEnd?.cancel()
        recoveryEnd = nil
        UserDefaults.standard.removeObject(forKey: Self.workoutIdKey)
        workoutId = nil
        launchLapLength = nil
        session = nil
        builder = nil
        startDate = nil
        heartRate = nil
        isRunning = false
        isEnding = false
        isStarting = false
        stopRequested = false
        isFinishing = false
    }

    private func failed(_ session: HKWorkoutSession, _ error: Error) async {
        if let waiter = stopWaiters.removeValue(forKey: ObjectIdentifier(session)) { return waiter.resume(returning: .now) }
        guard session === self.session else { return }
        report("Workout session failed: \(error.localizedDescription)")
        flushReports(over: session)
        if isStarting {
            stopRequested = true
        } else {
            await finish(session, at: .now)
        }
    }

    private func receive(_ messages: [WatchWorkoutMessage], from session: HKWorkoutSession) {
        guard session === self.session, let workoutId else { return }
        // An end for another workout is stale: this one is Phoenix's current or has its own end coming.
        if messages.contains(where: { $0.end == true && $0.workoutId == workoutId }) {
            logger.info("iPhone ended the workout")
            end()
        }
        if let endAtMs = messages.last(where: { $0.workoutId == workoutId && $0.endAtMs != nil })?.endAtMs {
            endRecovery(at: endAtMs, of: workoutId)
        }
    }

    private func endRecovery(at endAtMs: Int64, of id: Int64) {
        recoveryEnd?.cancel()
        let wait = max(0, Double(endAtMs) / 1000 - Date().timeIntervalSince1970)
        recoveryEnd = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            guard !Task.isCancelled, let self, self.workoutId == id else { return }
            self.logger.info("Recovery deadline reached without an end from the iPhone; ending")
            self.end()
        }
    }

    private func send(_ message: WatchWorkoutMessage, over session: HKWorkoutSession) async {
        guard let data = try? JSONEncoder().encode(message) else { return }
        do {
            try await session.sendToRemoteWorkoutSession(data: data)
        } catch {
            logger.error("Message to iPhone failed: \(error.localizedDescription)")
        }
    }

    private func didCollect(heartRate bpm: Double, at date: Date, from builder: HKLiveWorkoutBuilder) async {
        guard builder === self.builder, isRunning, let session else { return }
        heartRate = bpm
        await send(WatchWorkoutMessage(workoutId: workoutId, heartRate: bpm, timeMs: date.epochMs), over: session)
    }
}

extension WorkoutManager: HKWorkoutSessionDelegate {
    nonisolated func workoutSession(
        _ workoutSession: HKWorkoutSession,
        didChangeTo toState: HKWorkoutSessionState,
        from fromState: HKWorkoutSessionState,
        date: Date
    ) {
        guard toState == .stopped || toState == .ended else { return }
        Task { @MainActor in
            if let waiter = stopWaiters.removeValue(forKey: ObjectIdentifier(workoutSession)) {
                waiter.resume(returning: date)
            } else if toState == .stopped {
                await finish(workoutSession, at: date)
            }
        }
    }

    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: Error) {
        Task { @MainActor in
            await failed(workoutSession, error)
        }
    }

    nonisolated func workoutSession(
        _ workoutSession: HKWorkoutSession,
        didReceiveDataFromRemoteWorkoutSession data: [Data]
    ) {
        let messages = data.compactMap { try? JSONDecoder().decode(WatchWorkoutMessage.self, from: $0) }
        Task { @MainActor in
            receive(messages, from: workoutSession)
        }
    }
}

extension WorkoutManager: HKLiveWorkoutBuilderDelegate {
    nonisolated func workoutBuilder(_ workoutBuilder: HKLiveWorkoutBuilder, didCollectDataOf collectedTypes: Set<HKSampleType>) {
        guard collectedTypes.contains(Self.heartRateType),
              let statistics = workoutBuilder.statistics(for: Self.heartRateType),
              let bpm = statistics.mostRecentQuantity()?.doubleValue(for: .count().unitDivided(by: .minute())),
              let measuredAt = statistics.mostRecentQuantityDateInterval()?.end
        else { return }
        Task { @MainActor in
            await didCollect(heartRate: bpm, at: measuredAt, from: workoutBuilder)
        }
    }

    nonisolated func workoutBuilderDidCollectEvent(_ workoutBuilder: HKLiveWorkoutBuilder) {}
}

private extension Date {
    var epochMs: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}
