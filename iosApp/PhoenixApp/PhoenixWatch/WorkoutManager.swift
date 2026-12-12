import Foundation
import HealthKit
import WatchKit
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
    /// Watch → iPhone: a heartbeat every `heartbeatInterval` while recording, so Phoenix notices a silent watch.
    var alive: Bool?
    /// Watch → iPhone: the watch ended the workout without an `end` from Phoenix, and why
    /// (`endedByUser` for the End button). Phoenix relaunches the watch unless the user ended it.
    var endedOnWatch: String?
    /// Watch → iPhone, with `started`: this watch sends heartbeats and `endedOnWatch`, so Phoenix may relaunch it.
    var heartbeat: Bool?
    /// Watch → iPhone, with `started`: which watch and Phoenix watch app build is recording, for Phoenix's traces.
    var watchModel: String?
    var watchOs: String?
    var watchAppBuild: String?
    /// iPhone → watch: the set in focus, in a message of its own whenever it changes,
    /// with the time (epoch ms) the Phoenix workout started.
    var set: WatchSetProgress?
    var startedAtMs: Int64?
    /// iPhone → watch, with `endAtMs`: when the recovery began (epoch ms).
    var recoveryStartedAtMs: Int64?
    /// iPhone → watch: one tap at the rep cue, in a message of its own.
    var repCueAtMs: Int64?

    /// Recording began for `workoutId`; names this watch and its app build.
    @MainActor
    static func recording(workoutId: Int64?, lapLength: Double? = nil) -> WatchWorkoutMessage {
        WatchWorkoutMessage(
            workoutId: workoutId,
            started: true,
            lapLength: lapLength,
            heartbeat: true,
            watchModel: modelIdentifier(),
            watchOs: WKInterfaceDevice.current().systemVersion,
            watchAppBuild: Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String
        )
    }
}

/// HealthKit can batch messages after a delay. Tap only for the latest fresh rep in a delivery.
struct RepCue {
    private var lastTapMs: Int64?

    mutating func consume(_ messages: [WatchWorkoutMessage], workoutId: Int64, nowMs: Int64) -> Bool {
        guard let latest = messages.compactMap({ $0.workoutId == workoutId ? $0.repCueAtMs : nil }).max(),
              latest > (lastTapMs ?? 0), (nowMs - 1500...nowMs + 1500).contains(latest) else { return false }
        lastTapMs = latest
        return true
    }
}

/// "Watch7,1"; WKInterfaceDevice only says "Apple Watch".
private func modelIdentifier() -> String {
    var info = utsname()
    uname(&info)
    return withUnsafeBytes(of: &info.machine) { bytes in
        String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self)
    }
}

/// The `endedOnWatch` reason for the End button; matches `WATCH_ENDED_BY_USER` in the iOS app.
let endedByUser = "user"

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

    /// Phoenix treats a watch that sends nothing for 30 s as stopped; heart rate alone can pause.
    private static let heartbeatInterval: Duration = .seconds(10)

    @Published private(set) var heartRate: Double?
    @Published private(set) var startDate: Date?
    @Published private(set) var isRunning = false
    @Published private(set) var isEnding = false
    /// The set in focus on the iPhone; nil until Phoenix sends one (an older Phoenix never does).
    @Published private(set) var setProgress: WatchSetProgress?
    /// When Phoenix finished the workout and the recovery began.
    @Published private(set) var recoveryStartedAt: Date?
    /// When the Phoenix workout began; it outlives a watch relaunch mid-workout, unlike `startDate`.
    @Published private(set) var phoenixStartDate: Date?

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
    /// The pending launch was Phoenix's automatic relaunch, so the user's End still vetoes it.
    private var pendingAutomatic = false
    private var durationCap: Task<Void, Never>?
    /// Ends a recovering workout at the time Phoenix sent, in case Phoenix is suspended and its `end` never comes.
    private var recoveryEnd: Task<Void, Never>?
    private var heartbeat: Task<Void, Never>?
    /// Taps the wrist when the countdown on screen (rest, or a timed set) runs out.
    private let countdownCue = CountdownCue()
    private var repCue = RepCue()
    /// Why the watch is ending the workout itself; nil when Phoenix ended it (it already knows).
    private var endReason: String?
    /// Phoenix sent `end` (or its recovery deadline passed), so the watch reports nothing back.
    private var endedByPhone = false
    private static let userEndedWorkoutIdKey = "PhoenixUserEndedWorkoutId"

    /// The workout the user ended with End. Phoenix's own relaunches of it are ignored; Retry is not.
    /// Persisted: watchOS may relaunch the app for Phoenix's relaunch after terminating it.
    private var userEndedWorkoutId: Int64? {
        get { (UserDefaults.standard.object(forKey: Self.userEndedWorkoutIdKey) as? NSNumber)?.int64Value }
        set {
            if let newValue { UserDefaults.standard.set(NSNumber(value: newValue), forKey: Self.userEndedWorkoutIdKey) }
            else { UserDefaults.standard.removeObject(forKey: Self.userEndedWorkoutIdKey) }
        }
    }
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
        // Phoenix marks its own relaunches with an unknown location; Retry and new workouts are indoor.
        let automatic = configuration.locationType == .unknown
        logger.info("Launched for Phoenix workout \(id)\(automatic ? " (automatic relaunch)" : "")")
        if automatic, id == userEndedWorkoutId {
            // The report of the user's End did not reach Phoenix: honour End rather than restart the workout.
            logger.info("Ignoring Phoenix's automatic relaunch of workout \(id): it was ended on the watch")
            return
        }
        if !automatic { userEndedWorkoutId = nil }
        if id == workoutId, isRunning, !isEnding, let session {
            guard session.state == .running || session.state == .paused else {
                // HealthKit already stopped it and its callback is still on the way: record it again once saved.
                logger.info("Phoenix relaunched workout \(id) after it stopped; restarting it once saved")
                pendingWorkoutId = id
                pendingAutomatic = automatic
                return
            }
            // Phoenix launched again for the same workout (Connect watch, or it lost touch): announce it again.
            logger.info("Already recording Phoenix workout \(id); announcing it again")
            let started = WatchWorkoutMessage.recording(workoutId: id, lapLength: launchLapLength)
            if await send(started, over: session) { return }
            // Phoenix cannot hear this session: mirror it again, then announce it, unless it stopped meanwhile.
            let stillRecording = {
                self.session === session && !self.isEnding && (session.state == .running || session.state == .paused)
            }
            guard stillRecording(), await mirrorToPhone(session, while: stillRecording), stillRecording() else { return }
            await send(started, over: session)
            return
        }
        if id == pendingWorkoutId { return }
        if id == workoutId, isEnding {
            // Phoenix relaunched the workout the watch is ending by itself: record it again once this one is saved.
            logger.info("Phoenix relaunched workout \(id) while it ends; restarting it once saved")
            pendingWorkoutId = id
            pendingAutomatic = automatic
            return
        }
        if id == workoutId { return }
        launchLapLength = configuration.lapLength?.doubleValue(for: .meter())
        if isStarting || session != nil {
            pendingWorkoutId = id
            pendingAutomatic = automatic
            // Phoenix ended the current workout before starting this one.
            endedByPhone = true
            end(reason: nil)
            return
        }
        await run(id)
    }

    /// The End button on the watch.
    func endByUser() {
        userEndedWorkoutId = workoutId
        end(reason: endedByUser)
    }

    /// Ends the workout: it stops and saves once recording, or is abandoned while still starting. [reason] is
    /// sent to Phoenix when the watch, not Phoenix, ends it; nil when Phoenix asked.
    func end(reason: String?) {
        if isStarting {
            stopRequested = true
            return
        }
        guard let session, !isEnding else { return }
        isEnding = true
        endReason = reason
        logger.info("Ending workout session (\(reason ?? "ended by Phoenix"))")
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
            end(reason: "stopped while starting")
        }
        await send(WatchWorkoutMessage.recording(workoutId: id, lapLength: launchLapLength), over: session)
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
        await send(WatchWorkoutMessage.recording(workoutId: workoutId), over: session)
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
            self.end(reason: "3 hour limit")
        }
        heartbeat?.cancel()
        heartbeat = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: Self.heartbeatInterval)
                guard !Task.isCancelled, let self, self.session === session, self.isRunning, !self.isEnding else { return }
                await self.send(WatchWorkoutMessage(workoutId: self.workoutId, alive: true, heartbeat: true), over: session)
            }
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
        if endReason == nil, !endedByPhone {
            // Stopped without end(): by the system or a failure.
            endReason = "stopped"
        }
        if let reason = endReason {
            // Tell Phoenix first, while the mirror is still up: it shows the watch as stopped and relaunches it.
            await send(WatchWorkoutMessage(workoutId: workoutId, endedOnWatch: reason), over: session)
        }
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
        let automatic = pendingAutomatic
        pendingAutomatic = false
        if automatic, id == userEndedWorkoutId {
            // Queued before the user confirmed End: honour End.
            logger.info("Dropping Phoenix's queued automatic relaunch of workout \(id): it was ended on the watch")
            return
        }
        await run(id)
    }

    private func reset() {
        durationCap?.cancel()
        durationCap = nil
        recoveryEnd?.cancel()
        recoveryEnd = nil
        heartbeat?.cancel()
        heartbeat = nil
        countdownCue.cancel()
        repCue = RepCue()
        setProgress = nil
        recoveryStartedAt = nil
        phoenixStartDate = nil
        endReason = nil
        endedByPhone = false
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
            if endReason == nil, !endedByPhone { endReason = "failed: \(error.localizedDescription)" }
            await finish(session, at: .now)
        }
    }

    private func receive(_ messages: [WatchWorkoutMessage], from session: HKWorkoutSession) {
        guard session === self.session, let workoutId else { return }
        // An end for another workout is stale: this one is Phoenix's current or has its own end coming.
        if messages.contains(where: { $0.end == true && $0.workoutId == workoutId }) {
            logger.info("iPhone ended the workout")
            endedByPhone = true
            end(reason: nil)
        }
        if let message = messages.last(where: { $0.workoutId == workoutId && $0.endAtMs != nil }), let endAtMs = message.endAtMs {
            recoveryStartedAt = message.recoveryStartedAtMs.map(Date.init(epochMs:)) ?? recoveryStartedAt ?? .now
            endRecovery(at: endAtMs, of: workoutId)
        }
        if isRunning, !isEnding, recoveryStartedAt == nil,
           repCue.consume(messages, workoutId: workoutId, nowMs: Date.now.epochMs) {
            WKInterfaceDevice.current().play(.click)
        }
        if let message = messages.last(where: { $0.workoutId == workoutId && $0.set?.isSupported == true }),
           let progress = message.set {
            if let startedAtMs = message.startedAtMs { phoenixStartDate = Date(epochMs: startedAtMs) }
            show(progress)
        }
    }

    private func show(_ progress: WatchSetProgress) {
        setProgress = progress
        countdownCue.follow(progress)
    }

    private func endRecovery(at endAtMs: Int64, of id: Int64) {
        recoveryEnd?.cancel()
        let wait = max(0, Double(endAtMs) / 1000 - Date().timeIntervalSince1970)
        recoveryEnd = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            guard !Task.isCancelled, let self, self.workoutId == id else { return }
            self.logger.info("Recovery deadline reached without an end from the iPhone; ending")
            // Phoenix already ended it, or is suspended: an ended-on-watch report would be ignored.
            self.endedByPhone = true
            self.end(reason: nil)
        }
    }

    /// Sends [message] to Phoenix; false if it could not be sent.
    @discardableResult
    private func send(_ message: WatchWorkoutMessage, over session: HKWorkoutSession) async -> Bool {
        guard let data = try? JSONEncoder().encode(message) else { return false }
        do {
            try await session.sendToRemoteWorkoutSession(data: data)
            return true
        } catch {
            logger.error("Message to iPhone failed: \(error.localizedDescription)")
            return false
        }
    }

    private func didCollect(heartRate bpm: Double, at date: Date, from builder: HKLiveWorkoutBuilder) async {
        // Nothing after the stop: a late sample must not look like a live workout to Phoenix.
        guard builder === self.builder, isRunning, !isEnding, let session else { return }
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

extension Date {
    var epochMs: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }

    init(epochMs: Int64) {
        self.init(timeIntervalSince1970: Double(epochMs) / 1000)
    }
}

#if DEBUG
extension WorkoutManager {
    /// Simulator screenshots: launched with `-PhoenixWatchPreview <name>` (see `WatchSetProgress.preview`),
    /// shows a sample workout without HealthKit or an iPhone.
    func showPreviewIfRequested() {
        guard let name = UserDefaults.standard.string(forKey: "PhoenixWatchPreview"),
              let preview = WatchSetProgress.preview(name) else { return }
        startDate = Date.now.addingTimeInterval(-preview.elapsed)
        heartRate = preview.heartRate
        isRunning = true
        setProgress = preview.progress
        recoveryStartedAt = preview.recoveryStartedAt
    }
}
#endif
