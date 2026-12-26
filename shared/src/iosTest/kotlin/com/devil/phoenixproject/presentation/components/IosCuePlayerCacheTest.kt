package com.devil.phoenixproject.presentation.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Issue #1490: cue players are created on demand and only a few are kept, so
 * the app never holds the whole ~124-clip pool. Eviction must never cut off a
 * cue that is still playing.
 */
class IosCuePlayerCacheTest {

    private class FakePlayer(val name: String) {
        var playing = false
        var stops = 0
        var throwOnStop = false
    }

    private val created = mutableListOf<String>()

    private fun cache(capacity: Int) = IosCuePlayerCache<String, FakePlayer>(
        capacity = capacity,
        isPlaying = { it.playing },
        stop = { player ->
            player.stops++
            player.playing = false
            if (player.throwOnStop) throw IllegalStateException("stop failed")
        },
    )

    private fun IosCuePlayerCache<String, FakePlayer>.get(name: String): FakePlayer? =
        getOrCreate(name) { created += name; FakePlayer(name) }

    @Test
    fun createsOnFirstUseAndReusesAfterwards() {
        val cache = cache(capacity = 2)
        assertEquals(0, cache.size, "nothing is created up front")

        val first = cache.get("rep_complete_strong")
        assertSame(first, cache.get("rep_complete_strong"))
        assertEquals(listOf("rep_complete_strong"), created)
        assertEquals(1, cache.size)
    }

    @Test
    fun failedCreationCachesNothingAndIsRetried() {
        val cache = cache(capacity = 2)
        assertNull(cache.getOrCreate("beep") { null })
        assertEquals(0, cache.size)

        assertEquals("beep", cache.get("beep")?.name)
        assertEquals(1, cache.size)
    }

    @Test
    fun evictsLeastRecentlyUsedIdlePlayerAndStopsIt() {
        val cache = cache(capacity = 2)
        val a = cache.get("a")!!
        val b = cache.get("b")!!
        cache.get("a") // a is now the most recently used

        cache.get("c")

        assertEquals(2, cache.size)
        assertEquals(1, b.stops, "the least recently used idle player is stopped")
        assertEquals(0, a.stops)
        assertSame(a, cache.get("a"), "a was kept")
        cache.get("b")
        assertEquals(listOf("a", "b", "c", "b"), created, "b was evicted and is created again")
    }

    @Test
    fun neverEvictsAPlayingCue() {
        val cache = cache(capacity = 2)
        val a = cache.get("a")!!.apply { playing = true }
        val b = cache.get("b")!!.apply { playing = true }

        val c = cache.get("c")!!

        assertEquals(3, cache.size, "playing cues may push the cache past capacity")
        assertEquals(0, a.stops)
        assertEquals(0, b.stops)
        assertEquals(0, c.stops, "the player being handed out is never evicted")

        a.playing = false
        cache.get("d")
        assertEquals(2, cache.size, "trimming resumes once cues finish")
        assertEquals(1, a.stops)
        assertEquals(1, c.stops)
        assertEquals(0, b.stops)
        assertSame(b, cache.get("b"))
    }

    @Test
    fun clearStopsEveryPlayerIncludingPlayingOnesAndIgnoresStopErrors() {
        val cache = cache(capacity = 4)
        val a = cache.get("a")!!.apply { playing = true }
        val b = cache.get("b")!!.apply { throwOnStop = true }

        assertEquals(2, cache.clear())

        assertEquals(0, cache.size)
        assertEquals(1, a.stops)
        assertEquals(1, b.stops)
        cache.get("a")
        assertEquals(listOf("a", "b", "a"), created, "a cleared player is recreated on next use")
    }

    @Test
    fun capacityMustBePositive() {
        assertFailsWith<IllegalArgumentException> { cache(capacity = 0) }
        assertEquals(0, cache(capacity = 1).size)
    }
}
