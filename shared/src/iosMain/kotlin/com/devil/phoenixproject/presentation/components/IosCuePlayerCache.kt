package com.devil.phoenixproject.presentation.components

/**
 * Issue #1490: a small, lazily filled set of cue players.
 *
 * [IosSoundManager] used to create and `prepareToPlay()` all ~124 cue clips at
 * start-up and again on every foreground. A prepared `AVAudioPlayer` keeps the
 * audio hardware it acquired until it plays to the end or is stopped, so the
 * app held that many output acquisitions for as long as it ran. In #1490 the
 * trainer connection stalled only while Phoenix's audio was routed to
 * Powerbeats Pro 2, and iOS reset its media services within seconds.
 *
 * Players are now created only when a cue needs one and are prepared just
 * before they play, so an idle app holds no prepared player. The cache keeps
 * at most [capacity] players for quick replays, evicting the least recently
 * used first. A player that is still playing, or the one being handed out, is
 * never evicted, so trimming can't cut a cue off. While every other entry is
 * playing, the cache can briefly hold more than [capacity].
 *
 * Pure Kotlin (no UIKit/AVFAudio) so the eviction rules can be unit tested.
 */
internal class IosCuePlayerCache<K : Any, P : Any>(
    private val capacity: Int,
    private val isPlaying: (P) -> Boolean,
    private val stop: (P) -> Unit,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    // Iteration order runs from least to most recently used.
    private val entries = LinkedHashMap<K, P>()

    val size: Int get() = entries.size

    /**
     * Returns the cached player for [key], marking it most recently used, or
     * one from [create]. Returns null, and caches nothing, when [create] does.
     */
    fun getOrCreate(key: K, create: () -> P?): P? {
        entries.remove(key)?.let { cached ->
            entries[key] = cached
            return cached
        }
        val created = create() ?: return null
        entries[key] = created
        trim(protect = key)
        return created
    }

    /** Stops and drops every cached player. Returns how many were dropped. */
    fun clear(): Int {
        val dropped = entries.size
        entries.values.forEach(::stopQuietly)
        entries.clear()
        return dropped
    }

    private fun trim(protect: K) {
        val iterator = entries.entries.iterator()
        while (entries.size > capacity && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key == protect || isPlaying(entry.value)) continue
            stopQuietly(entry.value)
            iterator.remove()
        }
    }

    private fun stopQuietly(player: P) {
        try {
            stop(player)
        } catch (_: Exception) {
            // Ignore cleanup errors, as stopAndClearPlayers() always has.
        }
    }
}
