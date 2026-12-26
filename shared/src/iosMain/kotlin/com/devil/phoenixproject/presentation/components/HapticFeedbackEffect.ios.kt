@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.devil.phoenixproject.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.VulgarTier
import com.devil.phoenixproject.presentation.manager.ExerciseCountdownCuePolicy
import com.devil.phoenixproject.util.IosAudioDiagnostics
import kotlinx.coroutines.flow.SharedFlow
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryAmbient
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionInterruptionWasSuspendedKey
import platform.AVFAudio.AVAudioSessionMediaServicesWereLostNotification
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSBundle
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.darwin.NSObjectProtocol

private val log = Logger.withTag("HapticFeedbackEffect.ios")
private const val AUDIO_DIAGNOSTIC_TAG = "IosWorkoutAudio"

/**
 * iOS implementation of HapticFeedbackEffect using UIKit haptic generators
 * and AVAudioPlayer for sound playback.
 *
 * Uses UIImpactFeedbackGenerator for workout events and UINotificationFeedbackGenerator
 * for completion/error states. Different haptic patterns are applied based on event type.
 * Sound files should be bundled in the iOS app as .caf or .m4a files.
 */
@Composable
actual fun HapticFeedbackEffect(hapticEvents: SharedFlow<HapticEvent>) {
    // Initialize sound players for each event type
    val soundPlayers = remember { IosSoundManager() }

    // Cleanup sound players when leaving composition
    DisposableEffect(Unit) {
        onDispose {
            soundPlayers.release()
        }
    }

    LaunchedEffect(hapticEvents) {
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "collector_start")
        try {
            hapticEvents.collect { event ->
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "cue_received") { "cue=${event::class.simpleName}" }
                // Play haptic feedback
                playHapticFeedback(event)
                // Play sound (if available)
                soundPlayers.playSound(event)
            }
        } finally {
            IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "collector_stop")
        }
    }
}

internal val IOS_EVENT_SOUND_FILES: Map<HapticEvent, String> = mapOf(
    HapticEvent.REP_COMPLETED to "rep_complete_strong", // Issue #490: distinct regular rep cue
    HapticEvent.FINAL_REP to "boopbeepbeep", // Issue #100: Distinct final rep sound
    HapticEvent.WARMUP_COMPLETE to "beepboop",
    HapticEvent.WORKOUT_COMPLETE to "boopbeepbeep",
    HapticEvent.WORKOUT_START to "chirpchirp",
    HapticEvent.WORKOUT_END to "chirpchirp",
    HapticEvent.REST_ENDING to "restover",
    HapticEvent.DISCO_MODE_UNLOCKED to "discomode",
    // Issue #611: Dominatrix easter-egg unlock SFX
    HapticEvent.DOMINATRIX_MODE_UNLOCKED to "dominatrix_unlock",
    // Issue #100: Warmup-to-working transition (ascending tone)
    HapticEvent.WARMUP_TO_WORKING to "beepboop",
    // Issue #1356: Just Lift/Echo auto-start readiness cue (distinct asset, not chirpchirp)
    HapticEvent.AUTO_START_READY to "auto_start_ready",
    // Issue #1392: power-loss near-limit cue (reuses the beepboop asset)
    HapticEvent.POWER_NEAR_LIMIT to "beepboop",
    // ERROR and VELOCITY_THRESHOLD_REACHED are haptic-only (Issue #1442);
    // BADGE_EARNED, PERSONAL_RECORD, REP_COUNT_ANNOUNCED, COUNTDOWN_TICK handled separately
)

internal val IOS_BADGE_SOUND_FILES: List<String> = listOf(
    "absolute_domination",
    "absolute_unit",
    "another_milestone_crushed",
    "beast_mode",
    "insane_performance",
    "maxed_out",
    "new_peak_achieved",
    "new_record_secured",
    "no_ones_stopping_you_now",
    "power",
    "pr",
    "pressure_create_greatness",
    "record",
    "shattered",
    "strenght_unlocked",
    "that_bar_never_stood_a_chance",
    "that_was_a_demolition",
    "that_was_god_mode",
    "that_was_monster_level",
    "that_was_next_tier_strenght",
    "that_was_pure_savagery",
    "the_grind_continues",
    "the_grind_is_real",
    "this_is_what_champions_are_made",
    "unchained_power",
    "unstoppable",
    "victory",
    "you_crushed_that",
    "you_dominated_that_set",
    "you_just_broke_your_limits",
    "you_just_destroyed_that_weight",
    "you_just_levelled_up",
    "you_went_full_throttle",
)

internal val IOS_PR_SOUND_FILES: List<String> = listOf(
    "new_personal_record",
    "new_personal_record_2",
)

internal data class IosNumberedPoolSpec(
    val prefix: String,
    val count: Int,
    val label: String,
)

internal val IOS_ENCOURAGEMENT_POOL_SPECS: List<IosNumberedPoolSpec> = listOf(
    IosNumberedPoolSpec("encouragement", 15, "encouragement neutral sounds"),
    IosNumberedPoolSpec("vulgar_mild", 12, "vulgar mild sounds"),
    IosNumberedPoolSpec("vulgar_strong", 12, "vulgar strong sounds"),
    IosNumberedPoolSpec("dominatrix", 12, "dominatrix sounds"),
)

internal fun <T> List<T>.randomPoolEntry(): T =
    this[kotlin.random.Random.nextInt(size)]

internal fun <P : Any> loadNamedSoundPool(
    fileNames: List<String>,
    destination: MutableList<P?>,
    label: String,
    load: (String) -> P?,
) {
    fileNames.forEach { fileName ->
        load(fileName)?.let { destination.add(it) }
    }
    log.d { "Loaded ${destination.size} $label" }
}

internal fun <P : Any> loadNumberedSoundPool(
    prefix: String,
    count: Int,
    destination: MutableList<P?>,
    label: String,
    load: (String) -> P?,
) {
    for (i in 1..count) {
        load("${prefix}_${i.toString().padStart(2, '0')}")?.let { destination.add(it) }
    }
    log.d { "Loaded ${destination.size} $label" }
}

internal fun <P : Any> loadRepCountSoundPool(
    destination: MutableList<P?>,
    load: (String) -> P?,
) {
    for (i in 1..25) {
        val fileName = "rep_${i.toString().padStart(2, '0')}"
        val player = load(fileName)
        destination.add(player)
        if (player == null) {
            log.w { "Failed to load rep count sound: $fileName" }
        }
    }
    val loadedCount = destination.count { it != null }
    log.d { "Loaded $loadedCount/25 rep count sounds" }
}

internal fun <P : Any> selectIosSoundPlayer(
    event: HapticEvent,
    eventPlayers: Map<HapticEvent, P?>,
    badgePlayers: List<P?>,
    prPlayers: List<P?>,
    repCountPlayers: List<P?>,
    countdownTickPlayer: P?,
    neutralPlayers: List<P?>,
    mildPlayers: List<P?>,
    strongPlayers: List<P?>,
    dominatrixPlayers: List<P?>,
): P? = when (event) {
    is HapticEvent.ERROR, is HapticEvent.VELOCITY_THRESHOLD_REACHED -> null
    is HapticEvent.BADGE_EARNED -> if (badgePlayers.isNotEmpty()) badgePlayers.randomPoolEntry() else null
    is HapticEvent.PERSONAL_RECORD -> if (prPlayers.isNotEmpty()) prPlayers.randomPoolEntry() else null
    is HapticEvent.REP_COUNT_ANNOUNCED -> {
        val index = event.repNumber - 1
        if (index in repCountPlayers.indices) repCountPlayers[index] else null
    }
    is HapticEvent.COUNTDOWN_TICK -> countdownTickPlayer
    is HapticEvent.VERBAL_ENCOURAGEMENT -> when {
        !event.vulgarMode -> if (neutralPlayers.isNotEmpty()) neutralPlayers.randomPoolEntry() else null
        event.dominatrixMode && dominatrixPlayers.isNotEmpty() -> dominatrixPlayers.randomPoolEntry()
        event.dominatrixMode -> null
        event.vulgarTier == VulgarTier.MILD && mildPlayers.isNotEmpty() -> mildPlayers.randomPoolEntry()
        event.vulgarTier == VulgarTier.STRONG && strongPlayers.isNotEmpty() -> strongPlayers.randomPoolEntry()
        event.vulgarTier == VulgarTier.MIX -> {
            val combined = mildPlayers + strongPlayers
            if (combined.isNotEmpty()) combined.randomPoolEntry() else null
        }
        else -> if (neutralPlayers.isNotEmpty()) neutralPlayers.randomPoolEntry() else null
    }
    else -> eventPlayers[event]
}

/** A bundled cue clip, resolved once. Holds no audio resources (#1490). */
internal class IosCueSound(val fileName: String, val url: NSURL)

/**
 * Issue #1490: how many created players [IosSoundManager] keeps for replay.
 * Enough for the cues that overlap in a set (rep, rep count, encouragement,
 * final rep) and the countdown tick; players still playing are kept beyond it.
 */
internal const val IOS_CUE_PLAYER_CACHE_CAPACITY = 8

/**
 * Manages sound playback for iOS using AVAudioPlayer.
 * Resolves the bundled cue clips once and plays them for workout events.
 *
 * Issue #1490: the pools hold [IosCueSound] handles, not players. A player is
 * created when a cue first needs it and prepared just before it plays, so the
 * app holds no prepared player while idle (see [IosCuePlayerCache]).
 */
internal class IosSoundManager {
    private val eventSounds = mutableMapOf<HapticEvent, IosCueSound?>()
    private val badgeSounds = mutableListOf<IosCueSound?>()
    private val prSounds = mutableListOf<IosCueSound?>()
    private val repCountSounds = mutableListOf<IosCueSound?>()
    private var countdownTickSound: IosCueSound? = null // Issue #100

    // Issue #611: Verbal encouragement pools (unlock SFX is the event-keyed sounds map)
    private val encouragementNeutralSounds = mutableListOf<IosCueSound?>()
    private val encouragementMildSounds = mutableListOf<IosCueSound?>()
    private val encouragementStrongSounds = mutableListOf<IosCueSound?>()
    private val encouragementDominatrixSounds = mutableListOf<IosCueSound?>()

    // Issue #1490: created players, keyed by clip name.
    private val playerCache = IosCuePlayerCache<String, AVAudioPlayer>(
        capacity = IOS_CUE_PLAYER_CACHE_CAPACITY,
        isPlaying = { it.isPlaying() },
        stop = { it.stop() },
    )

    // Issue #522: Observer tokens for foreground + AVAudioSession interruption
    // notifications. Removed in release() to avoid leaking observers across
    // recompositions of HapticFeedbackEffect.
    private val lifecycleObservers = mutableListOf<NSObjectProtocol>()
    private var released = false

    // Issue #1357: session-recovery and player-rebuild flags, the rebuild cap
    // and the retry decision live in the UIKit-free IosSoundRecoveryPolicy.
    // Focus loss (background, interruption, background cue, refused play)
    // arms a rebuild, which discards the cached players; re-preparing them
    // alone left them silent until the app was restarted.
    private val recoveryPolicy = IosSoundRecoveryPolicy(
        object : IosSoundRecoveryHost {
            override fun activateSession(): Boolean = setupAudioSession()

            override fun rebuildPlayers(reason: String) {
                val dropped = stopAndClearPlayers()
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "player_cache_cleared") {
                    "reason=$reason dropped=$dropped"
                }
            }

            override fun recordRecovery(trigger: String, outcome: IosSoundRecoveryOutcome) {
                IosAudioDiagnostics.record(
                    AUDIO_DIAGNOSTIC_TAG,
                    "recovery_result",
                    warning = outcome == IosSoundRecoveryOutcome.ACTIVATION_FAILED,
                ) { "trigger=$trigger outcome=$outcome" }
            }
        },
    )

    init {
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "manager_init")
        recoveryPolicy.onInitialActivation(setupAudioSession())
        resolveAllSounds()
        installLifecycleObservers()
    }

    private fun soundCountsSummary(): String =
        "eventSounds=${eventSounds.values.count { it != null }} badge=${badgeSounds.count { it != null }} " +
            "pr=${prSounds.count { it != null }} rep=${repCountSounds.count { it != null }} " +
            "countdown=${countdownTickSound != null} neutral=${encouragementNeutralSounds.size} " +
            "mild=${encouragementMildSounds.size} strong=${encouragementStrongSounds.size} " +
            "dominatrix=${encouragementDominatrixSounds.size}"

    /** Looks up every clip in the bundle. Creates no players (#1490). */
    private fun resolveAllSounds() {
        resolveEventSounds()
        loadNamedSoundPool(IOS_BADGE_SOUND_FILES, badgeSounds, "badge celebration sounds", ::resolveSound)
        loadNamedSoundPool(IOS_PR_SOUND_FILES, prSounds, "PR celebration sounds", ::resolveSound)
        loadRepCountSoundPool(repCountSounds, ::resolveSound)
        // Issue #611: verbal encouragement pools (PR #612 Sounds/ drop-in names).
        val targets = listOf(
            encouragementNeutralSounds,
            encouragementMildSounds,
            encouragementStrongSounds,
            encouragementDominatrixSounds,
        )
        IOS_ENCOURAGEMENT_POOL_SPECS.zip(targets).forEach { (spec, destination) ->
            loadNumberedSoundPool(spec.prefix, spec.count, destination, spec.label, ::resolveSound)
        }
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "cue_sounds_resolved") {
            "${soundCountsSummary()} ${IosAudioDiagnostics.sessionDetails()}"
        }
    }

    private fun clearSoundHandles() {
        eventSounds.clear()
        countdownTickSound = null
        listOf(
            badgeSounds,
            prSounds,
            repCountSounds,
            encouragementNeutralSounds,
            encouragementMildSounds,
            encouragementStrongSounds,
            encouragementDominatrixSounds,
        ).forEach { it.clear() }
    }

    /**
     * Returns whether the shared session is active afterwards.
     *
     * Issue #1357: a refused activation (another app's session still tearing
     * down as we foreground) used to be logged and then forgotten. Callers
     * keep the result so the next cue can retry.
     */
    private fun setupAudioSession(): Boolean {
        return try {
            val session = AVAudioSession.sharedInstance()
            // Use Ambient category with MixWithOthers to play alongside music,
            // but do not downgrade an active PlayAndRecord session owned by
            // SafeWordListener. AVAudioSession is process-wide; switching back
            // to Ambient during a workout would break microphone input.
            if (session.category != AVAudioSessionCategoryPlayAndRecord) {
                IosAudioDiagnostics.nativeResult(AUDIO_DIAGNOSTIC_TAG, "set_category_ambient") { error ->
                    session.setCategory(
                        AVAudioSessionCategoryAmbient,
                        AVAudioSessionCategoryOptionMixWithOthers,
                        error,
                    )
                }
            } else {
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "preserve_play_and_record") {
                    IosAudioDiagnostics.sessionDetails()
                }
            }
            IosAudioDiagnostics.nativeResult(AUDIO_DIAGNOSTIC_TAG, "activate") { error ->
                session.setActive(true, error)
            }
        } catch (e: Exception) {
            IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "session_setup_exception", warning = true)
            log.w { "Failed to setup audio session: ${e.message}" }
            false
        }
    }

    private fun isAppActive(): Boolean =
        UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive

    /**
     * Issue #522: Observe iOS app-foreground and AVAudioSession interruption
     * notifications so that voice prompts and sound effects resume after the
     * user backgrounds then foregrounds the app, or after a phone call /
     * Siri / Alarm interruption ends. On either event we re-activate the
     * session. Issue #1357: the cached AVAudioPlayer instances can become
     * invalid when the underlying AVAudioSession tears itself down during
     * backgrounding, and prepareToPlay() does not revive them, so a background
     * transition or interruption Began arms a rebuild that discards them for
     * that recovery. Issue #1490: recovery never prepares players; each cue
     * prepares its own.
     */
    private fun installLifecycleObservers() {
        if (released) return
        val center = NSNotificationCenter.defaultCenter

        val foregroundObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue(),
            usingBlock = { _ ->
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "app_active") {
                    "released=$released ${IosAudioDiagnostics.sessionDetails()}"
                }
                recoverAudioSession()
            },
        )
        val interruptionObserver = center.addObserverForName(
            name = AVAudioSessionInterruptionNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue(),
            usingBlock = { notification ->
                val userInfo = notification?.userInfo
                val typeValue = (userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)
                    ?.unsignedLongLongValue
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "interruption") {
                    "type=$typeValue options=${(userInfo?.get(AVAudioSessionInterruptionOptionKey) as? NSNumber)?.unsignedLongLongValue} " +
                        "wasSuspended=${(userInfo?.get(AVAudioSessionInterruptionWasSuspendedKey) as? NSNumber)?.boolValue} " +
                        "released=$released ${IosAudioDiagnostics.sessionDetails()}"
                }
                // "Began" means the system has already deactivated us. Arm
                // reactivation and a pool rebuild so the next foreground cue
                // recovers even if "ended" never arrives, which iOS does not
                // guarantee (Issue #1357).
                if (typeValue == AVAudioSessionInterruptionTypeBegan) {
                    recoveryPolicy.onInterruptionBegan()
                } else if (typeValue == AVAudioSessionInterruptionTypeEnded) {
                    recoverAudioSession()
                }
            },
        )
        // Issue #1357: after a media services reset every AVAudioPlayer is
        // dead and prepareToPlay() cannot revive it, so discard them.
        val mediaResetObserver = center.addObserverForName(
            name = AVAudioSessionMediaServicesWereResetNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue(),
            usingBlock = { _ ->
                rebuildAfterMediaServicesReset()
            },
        )
        // Issue #1357: the system can invalidate the cached players while we
        // are backgrounded, so entering the background arms a pool rebuild
        // for the next foreground recovery. Nothing runs in the background.
        val backgroundObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue(),
            usingBlock = { _ ->
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "app_background") {
                    "released=$released ${IosAudioDiagnostics.sessionDetails()}"
                }
                if (!released) recoveryPolicy.onEnteredBackground()
            },
        )
        lifecycleObservers += foregroundObserver
        lifecycleObservers += interruptionObserver
        lifecycleObservers += mediaResetObserver
        lifecycleObservers += backgroundObserver
        // Observation only: these notifications do not add recovery or change session ownership.
        // (The media services reset rebuild and the background arming above are separate observers.)
        listOf(
            UIApplicationWillResignActiveNotification to "app_resign_active",
            AVAudioSessionRouteChangeNotification to "route_change",
            AVAudioSessionMediaServicesWereLostNotification to "media_services_lost",
            AVAudioSessionMediaServicesWereResetNotification to "media_services_reset",
        ).forEach { (name, event) ->
            try {
                lifecycleObservers += center.addObserverForName(
                    name = name,
                    `object` = null,
                    queue = NSOperationQueue.mainQueue(),
                    usingBlock = { notification ->
                        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, event) {
                            "released=$released routeReason=${(notification?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongLongValue} " +
                                IosAudioDiagnostics.sessionDetails()
                        }
                    },
                )
            } catch (_: Exception) {
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "diagnostic_observer_failed", warning = true) { "event=$event" }
            }
        }
    }

    /**
     * Issue #1357: activates the session, then discards the cached players
     * when focus loss armed a rebuild (stopAndClearPlayers() via the policy
     * host). Skipped while the app is not active or after release.
     */
    private fun recoverAudioSession() {
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "recovery_requested") { "released=$released" }
        if (released) return
        recoveryPolicy.recover(appActive = isAppActive(), trigger = "lifecycle")
    }

    private fun rebuildAfterMediaServicesReset() {
        if (released) return
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "invalidate_after_media_reset", warning = true)
        stopAndClearPlayers()
        recoveryPolicy.onMediaServicesReset(isAppActive())
    }

    private fun resolveEventSounds() {
        IOS_EVENT_SOUND_FILES.forEach { (event, fileName) ->
            eventSounds[event] = resolveSound(fileName)
        }

        // Issue #100: Countdown tick sound (reuses beep)
        countdownTickSound = resolveSound("beep")
    }

    private fun resolveSound(fileName: String): IosCueSound? {
        // Try different audio formats in order of preference
        val extensions = listOf("caf", "m4a", "wav", "mp3")

        for (ext in extensions) {
            val url = NSBundle.mainBundle.URLForResource(fileName, ext)
            if (url != null) return IosCueSound(fileName, url)
        }

        log.d { "Sound file not found: $fileName (tried: ${extensions.joinToString()})" }
        return null
    }

    /**
     * Issue #1490: the cached player for [sound], created on first use. Not
     * prepared here: the play path prepares it immediately before play().
     */
    private fun cachedPlayer(sound: IosCueSound): AVAudioPlayer? =
        playerCache.getOrCreate(sound.fileName) {
            try {
                AVAudioPlayer(sound.url, null).also { it.volume = 0.8f }
            } catch (e: Exception) {
                log.w { "Failed to create player for ${sound.fileName}: ${e.message}" }
                null
            }
        }

    fun playSound(event: HapticEvent) {
        // ERROR and VELOCITY_THRESHOLD_REACHED are haptic-only (Issue #1442)
        if (event is HapticEvent.ERROR || event is HapticEvent.VELOCITY_THRESHOLD_REACHED) {
            IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "cue_has_no_sound") { "cue=${event::class.simpleName}" }
            return
        }

        try {
            // Issue #1357: flagged recovery (which may rebuild the pool) runs
            // BEFORE a player is selected, and a refused play() gets one
            // recovery and one retry on a player re-selected afterwards. A
            // player captured before a rebuild is never played. While the app
            // is not active a cue only arms recovery for the next foreground.
            // Issue #1490: the player is looked up (or created) only here, so
            // a rebuild's discarded instance is never reused.
            val outcome = recoveryPolicy.playCue<AVAudioPlayer>(
                appActive = { isAppActive() },
                selectPlayer = {
                    selectIosSoundPlayer(
                        event = event,
                        eventPlayers = eventSounds,
                        badgePlayers = badgeSounds,
                        prPlayers = prSounds,
                        repCountPlayers = repCountSounds,
                        countdownTickPlayer = countdownTickSound,
                        neutralPlayers = encouragementNeutralSounds,
                        mildPlayers = encouragementMildSounds,
                        strongPlayers = encouragementStrongSounds,
                        dominatrixPlayers = encouragementDominatrixSounds,
                    )?.let(::cachedPlayer)
                },
                play = { player, isRetry ->
                    // Issue #522: Defensively re-prepare the chosen player. The
                    // lifecycle observers and the recovery policy own session
                    // reactivation so this hot path does not reconfigure the
                    // process-wide AVAudioSession on every cue or downgrade
                    // SafeWordListener's PlayAndRecord category.
                    val prepared = player.prepareToPlay()
                    // Reset to beginning if already playing
                    player.currentTime = 0.0
                    if (event is HapticEvent.COUNTDOWN_TICK) {
                        player.enableRate = true
                        player.rate = ExerciseCountdownCuePolicy.playbackRate(event.secondsRemaining)
                    }
                    val played = player.play()
                    IosAudioDiagnostics.record(
                        AUDIO_DIAGNOSTIC_TAG,
                        if (isRetry) "player_retry_result" else "player_result",
                        warning = !prepared || !played,
                    ) {
                        "cue=${event::class.simpleName} prepared=$prepared played=$played isPlaying=${player.isPlaying()} " +
                            "playerVolume=${player.volume} cachedPlayers=${playerCache.size} released=$released " +
                            IosAudioDiagnostics.sessionDetails()
                    }
                    played
                },
            )
            if (outcome == IosCuePlaybackOutcome.NO_PLAYER || outcome == IosCuePlaybackOutcome.RETRY_NO_PLAYER) {
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "player_missing", warning = true) {
                    "cue=${event::class.simpleName} outcome=$outcome released=$released ${IosAudioDiagnostics.sessionDetails()}"
                }
            }
        } catch (e: Exception) {
            IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "player_exception", warning = true) { "cue=${event::class.simpleName}" }
            log.w { "Sound playback failed for $event: ${e.message}" }
        }
    }

    fun release() {
        IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "manager_release")
        // Issue #522: Prevent late-arriving foreground / interruption
        // notifications from re-activating the session after we have already
        // torn it down, and remove the observers we installed in init.
        released = true
        recoveryPolicy.release()
        lifecycleObservers.forEach { observer ->
            try {
                NSNotificationCenter.defaultCenter.removeObserver(observer)
            } catch (e: Exception) {
                // Ignore cleanup errors
            }
        }
        lifecycleObservers.clear()

        stopAndClearPlayers()
        // Post-release cues must find no sound, so none can create a player.
        clearSoundHandles()

        try {
            // F063: AVAudioSession is process-wide. If SafeWordListener currently
            // holds it in playAndRecord for emergency voice detection, deactivating
            // here would break the microphone. Only deactivate when we are not
            // stepping on an active record session (mirrors the setup-time guard).
            val session = AVAudioSession.sharedInstance()
            if (session.category != AVAudioSessionCategoryPlayAndRecord) {
                IosAudioDiagnostics.nativeResult(AUDIO_DIAGNOSTIC_TAG, "deactivate") { error ->
                    session.setActive(
                        false,
                        AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                        error,
                    )
                }
            } else {
                IosAudioDiagnostics.record(AUDIO_DIAGNOSTIC_TAG, "deactivation_skipped_play_and_record")
                log.d { "Skipping audio-session deactivation: playAndRecord is active (safe-word listener owns it)" }
            }
        } catch (e: Exception) {
            // Ignore cleanup errors
        }
    }

    /**
     * Stops and discards every created player; the sound handles stay, so the
     * next cue creates a fresh player. Returns how many were discarded.
     */
    private fun stopAndClearPlayers(): Int = playerCache.clear()
}

/**
 * Play haptic feedback based on event type
 */
private fun playHapticFeedback(event: HapticEvent) {
    // REP_COUNT_ANNOUNCED has no haptic feedback - it's audio only
    if (event is HapticEvent.REP_COUNT_ANNOUNCED) return
    // Issue #611: VERBAL_ENCOURAGEMENT is audio-only - no haptic feedback
    if (event is HapticEvent.VERBAL_ENCOURAGEMENT) return

    try {
        when (event) {
            is HapticEvent.REP_COMPLETED -> {
                // Light impact for each rep
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.FINAL_REP -> {
                // Issue #100: Heavy impact for final rep — stands out from regular rep feedback
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.WARMUP_COMPLETE, is HapticEvent.WORKOUT_COMPLETE -> {
                // Success notification for completions
                val generator = UINotificationFeedbackGenerator()
                generator.prepare()
                generator.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            }

            is HapticEvent.WORKOUT_START, is HapticEvent.WORKOUT_END -> {
                // Medium impact for start/end
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.REST_ENDING -> {
                // Warning notification when rest is ending
                val generator = UINotificationFeedbackGenerator()
                generator.prepare()
                generator.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeWarning)
            }

            is HapticEvent.ERROR -> {
                // Error notification
                val generator = UINotificationFeedbackGenerator()
                generator.prepare()
                generator.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
            }

            is HapticEvent.DISCO_MODE_UNLOCKED, is HapticEvent.BADGE_EARNED, is HapticEvent.PERSONAL_RECORD -> {
                // Celebration - heavy impact followed by success notification
                val impactGenerator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                impactGenerator.prepare()
                impactGenerator.impactOccurred()
                // Follow with success notification for the celebration
                val notificationGenerator = UINotificationFeedbackGenerator()
                notificationGenerator.prepare()
                notificationGenerator.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            }

            // Issue #611: Dominatrix unlock - heavy impact matching the whip crack SFX
            is HapticEvent.DOMINATRIX_MODE_UNLOCKED -> {
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.COUNTDOWN_TICK -> {
                // Issue #100: Light tick for rest countdown
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.WARMUP_TO_WORKING -> {
                // Issue #100: Medium impact for warmup-to-working transition
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.VELOCITY_THRESHOLD_REACHED -> {
                // Issue #313: Heavy impact + warning notification for velocity threshold alert
                val impactGenerator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                impactGenerator.prepare()
                impactGenerator.impactOccurred()
                val notificationGenerator = UINotificationFeedbackGenerator()
                notificationGenerator.prepare()
                notificationGenerator.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeWarning)
            }

            // Issue #1392: power-loss near-limit cue — medium impact, distinct from the
            // velocity-threshold alert's heavy impact + warning notification.
            is HapticEvent.POWER_NEAR_LIMIT -> {
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
                generator.prepare()
                generator.impactOccurred()
            }

            // Issue #1356: Auto-start readiness — one firm impact, deliberately distinct
            // from WORKOUT_START's medium start impact.
            is HapticEvent.AUTO_START_READY -> {
                val generator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                generator.prepare()
                generator.impactOccurred()
            }

            is HapticEvent.REP_COUNT_ANNOUNCED -> {
                // No haptic for rep count announcement - audio only
            }

            // Issue #611: VERBAL_ENCOURAGEMENT is audio-only - early return at top of fn,
            // but the exhaustive when requires an explicit arm.
            is HapticEvent.VERBAL_ENCOURAGEMENT -> {
                // No haptic for verbal encouragement - audio only
            }
        }
    } catch (e: Exception) {
        log.w { "Haptic feedback failed for $event: ${e.message}" }
    }
}
