package com.devil.phoenixproject.domain.powerloss

import com.devil.phoenixproject.testutil.MonitorStreamBuilder
import com.devil.phoenixproject.testutil.MonitorStreamBuilder.Companion.mcpWatts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1392 — the per-attempt sample source: how the monitor read journal is cut into lifting
 * attempts and measured (MCP V1, per-cable ROM), and how stale, missing, rejected and dropped
 * reads, poll restarts, counter wraps and the warm-up boundary are handled. Every boundary is
 * pinned at equality.
 */
class ConcentricAttemptSegmenterTest {

    private val segmenter = ConcentricAttemptSegmenter()
    private val stream = MonitorStreamBuilder()

    /** Warm-up observed complete at the start of the stream; the handles then rest for 200 ms. */
    private fun workingStream() {
        segmenter.markWarmupComplete(stream.nowNs)
        stream.rest(20)
    }

    private fun drainAttempts(overflowed: Boolean = false): List<ConcentricAttempt> =
        segmenter.accept(stream.drain(overflowed))

    private fun singleAttempt(): ConcentricAttempt {
        val attempts = drainAttempts()
        assertEquals(1, attempts.size, attempts.toString())
        return attempts.single()
    }

    private fun assertMcp(expected: Float, attempt: ConcentricAttempt) {
        val mcp = assertNotNull(attempt.mcp.mcpWatts, "MCP unavailable: ${attempt.mcp.qualityReason}")
        assertEquals(expected, mcp, 0.01f)
        assertNull(attempt.mcp.qualityReason)
    }

    private fun assertUnavailable(reason: McpQualityReason, attempt: ConcentricAttempt) {
        assertNull(attempt.mcp.mcpWatts)
        assertEquals(reason, attempt.mcp.qualityReason)
        assertNull(attempt.romAMm, "ROM is never taken from contaminated data")
        assertNull(attempt.romBMm, "ROM is never taken from contaminated data")
        assertTrue(attempt.quality.contaminated)
    }

    // ── Sealing and measurement ────────────────────────────────────────────────

    @Test
    fun `a lift seals once at the top with MCP V1 and per-cable ROM`() {
        workingStream()
        stream.lift(velocityAMmS = 500f, romAMm = 400f)
        val attempt = singleAttempt()

        assertEquals(AttemptPhase.WORKING, attempt.phase)
        assertMcp(mcpWatts(20f, 500f), attempt)
        assertEquals(6, attempt.mcp.sampleCount, "Only the lifting reads are averaged")
        assertEquals(400f, attempt.romAMm)
        assertEquals(400f, attempt.romBMm)
        assertEquals(setOf(PowerCable.A, PowerCable.B), attempt.engagedCables)
        assertEquals(setOf(PowerCable.A, PowerCable.B), attempt.liftingCables)
        assertFalse(attempt.quality.contaminated)
        // Six lifting reads, the stop at the top and the first lowering read, 10 ms apart.
        assertEquals(70L, attempt.concentricDurationMs)
        assertEquals(attempt.startTicks + 7, attempt.sealTicks)
        assertEquals(stream.pollEpoch, attempt.pollEpoch)
    }

    @Test
    fun `consecutive lifts seal as separate attempts`() {
        workingStream()
        stream.lift(velocityAMmS = 500f)
        stream.lift(velocityAMmS = 400f)
        stream.lift(velocityAMmS = 300f)
        val attempts = drainAttempts()
        assertEquals(3, attempts.size)
        assertMcp(mcpWatts(20f, 500f), attempts[0])
        assertMcp(mcpWatts(20f, 400f), attempts[1])
        assertMcp(mcpWatts(20f, 300f), attempts[2])
        assertEquals(0, segmenter.noiseAttemptsDropped)
    }

    @Test
    fun `an attempt split across journal slices seals in the slice that holds its top`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        stream.sample(velocityA = 500f, positionA = 200f)
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = 500f, positionA = 300f)
        stream.lower(romAMm = 300f, romBMm = 300f)
        val attempt = singleAttempt()
        assertMcp(mcpWatts(20f, 500f), attempt)
        assertEquals(300f, attempt.romAMm)
        assertEquals(4, attempt.mcp.sampleCount)
    }

    @Test
    fun `MCP is the mean of per-read power and not the product of mean load and velocity`() {
        workingStream()
        stream.sample(velocityA = 200f, positionA = 0f, loadA = 10f)
        stream.sample(velocityA = 400f, positionA = 100f, loadA = 20f)
        stream.sample(velocityA = 600f, positionA = 200f, loadA = 30f)
        stream.lower(romAMm = 200f, romBMm = 200f)
        val attempt = singleAttempt()
        // Both cables: 2 × (10×200 + 20×400 + 30×600) / 3 = 18 667 kg·mm/s.
        val expected = 9.81f / 1000f * 2f * (10f * 200f + 20f * 400f + 30f * 600f) / 3f
        assertMcp(expected, attempt)
    }

    @Test
    fun `echo sets measure lifting power only - the heavier lowering never counts`() {
        workingStream()
        stream.lift(velocityAMmS = 500f, eccentricLoadKg = 40f)
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
    }

    @Test
    fun `too few lifting reads leave MCP unavailable but keep the measured range`() {
        workingStream()
        stream.lift(romAMm = 100f, concentricSamples = 2)
        val attempt = singleAttempt()
        assertNull(attempt.mcp.mcpWatts)
        assertEquals(McpQualityReason.INSUFFICIENT_SAMPLES, attempt.mcp.qualityReason)
        assertEquals(2, attempt.mcp.sampleCount)
        assertEquals(100f, attempt.romAMm, "A clean attempt keeps its range")
        assertFalse(attempt.quality.contaminated)
    }

    // ── Thresholds at equality ─────────────────────────────────────────────────

    @Test
    fun `forward velocity of exactly the start threshold never starts an attempt`() {
        workingStream()
        stream.sample(velocityA = 10f, positionA = 0f)
        stream.sample(velocityA = 10f, positionA = 50f)
        stream.sample(velocityA = 10f, positionA = 100f)
        stream.lower(romAMm = 100f, romBMm = 100f)
        assertEquals(emptyList(), drainAttempts())
        assertEquals(0, segmenter.noiseAttemptsDropped)
    }

    @Test
    fun `forward velocity just above the start threshold starts an attempt`() {
        workingStream()
        stream.sample(velocityA = 10.01f, positionA = 0f)
        stream.sample(velocityA = 10.01f, positionA = 50f)
        stream.sample(velocityA = 10.01f, positionA = 100f)
        stream.lower(romAMm = 100f, romBMm = 100f)
        val attempt = singleAttempt()
        assertMcp(mcpWatts(20f, 10.01f), attempt)
        assertEquals(100f, attempt.romAMm)
    }

    @Test
    fun `a 15 mm drop below the peak confirms the top - 14 mm does not`() {
        workingStream()
        for (i in 0..4) stream.sample(velocityA = 500f, positionA = 100f * i)
        stream.sample(velocityA = 0f, positionA = 400f)
        stream.sample(velocityA = -5f, positionA = 386f)
        assertEquals(emptyList(), drainAttempts(), "14 mm below the peak at a slow drift is not yet the top")
        stream.sample(velocityA = -5f, positionA = 385f)
        val sealAtNs = stream.nowNs
        val attempt = singleAttempt()
        assertEquals(sealAtNs, attempt.sealHostNs)
        assertEquals(400f, attempt.romAMm)
    }

    @Test
    fun `lowering faster than the start threshold confirms the top - exactly the threshold does not`() {
        workingStream()
        for (i in 0..4) stream.sample(velocityA = 500f, positionA = 100f * i)
        stream.sample(velocityA = 0f, positionA = 400f)
        stream.sample(velocityA = -10f, positionA = 399f)
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = -10.01f, positionA = 398f)
        assertEquals(1, drainAttempts().size)
    }

    @Test
    fun `a 50 mm rise is a lifting attempt`() {
        workingStream()
        stream.lift(romAMm = 50f)
        val attempt = singleAttempt()
        assertEquals(50f, attempt.romAMm)
        assertEquals(setOf(PowerCable.A, PowerCable.B), attempt.liftingCables)
    }

    @Test
    fun `a 49 mm rise is handle noise and gets no attempt`() {
        workingStream()
        stream.lift(romAMm = 49f)
        assertEquals(emptyList(), drainAttempts())
        assertEquals(1, segmenter.noiseAttemptsDropped)
        stream.lift(romAMm = 400f)
        assertEquals(1, drainAttempts().size, "Noise never disturbs the next attempt")
    }

    @Test
    fun `a sticking point keeps one attempt`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        stream.sample(velocityA = 500f, positionA = 200f)
        stream.sample(velocityA = 0f, positionA = 200f)
        stream.sample(velocityA = -5f, positionA = 195f)
        stream.sample(velocityA = 300f, positionA = 250f)
        stream.sample(velocityA = 300f, positionA = 325f)
        stream.sample(velocityA = 300f, positionA = 400f)
        stream.lower(romAMm = 400f, romBMm = 400f)
        val attempt = singleAttempt()
        assertEquals(400f, attempt.romAMm)
        // The stalled reads are not lifting reads: mean of three at 500 and three at 300.
        assertEquals(6, attempt.mcp.sampleCount)
        assertMcp(9.81f / 1000f * 40f * 400f, attempt)
    }

    // ── Cables ─────────────────────────────────────────────────────────────────

    @Test
    fun `single-cable lifts engage and measure only the moving cable`() {
        workingStream()
        stream.lift(velocityAMmS = 500f, velocityBMmS = 0f, romAMm = 400f, romBMm = 0f)
        val attempt = singleAttempt()
        assertEquals(setOf(PowerCable.A), attempt.engagedCables)
        assertEquals(setOf(PowerCable.A), attempt.liftingCables)
        assertEquals(400f, attempt.romAMm)
        assertEquals(0f, attempt.romBMm)
        assertMcp(mcpWatts(20f, 500f, 20f, 0f), attempt)
    }

    @Test
    fun `asymmetric cables are summed with their own loads and ranges`() {
        workingStream()
        stream.lift(
            velocityAMmS = 500f,
            velocityBMmS = 400f,
            romAMm = 400f,
            romBMm = 320f,
            loadAKg = 25f,
            loadBKg = 15f,
        )
        val attempt = singleAttempt()
        assertMcp(mcpWatts(25f, 500f, 15f, 400f), attempt)
        assertEquals(400f, attempt.romAMm)
        assertEquals(320f, attempt.romBMm)
    }

    @Test
    fun `the attempt stays open until every engaged cable has turned`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f, velocityB = 500f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 100f, velocityB = 500f, positionB = 100f)
        stream.sample(velocityA = 500f, positionA = 200f, velocityB = 500f, positionB = 200f)
        // A has reached its top; B is still lifting.
        stream.sample(velocityA = 0f, positionA = 200f, velocityB = 500f, positionB = 300f)
        stream.sample(velocityA = -300f, positionA = 150f, velocityB = 500f, positionB = 400f)
        stream.sample(velocityA = -300f, positionA = 100f, velocityB = 0f, positionB = 400f)
        assertEquals(emptyList(), drainAttempts(), "B has stopped but not yet reversed")
        stream.sample(velocityA = 0f, positionA = 100f, velocityB = -300f, positionB = 300f)
        val attempt = singleAttempt()
        assertEquals(200f, attempt.romAMm)
        assertEquals(400f, attempt.romBMm)
        assertEquals(5, attempt.mcp.sampleCount)
        // Per read: 20 000, 20 000, 20 000, 10 000, 10 000 kg·mm/s (a lowering cable adds nothing).
        assertMcp(9.81f / 1000f * 80_000f / 5f, attempt)
    }

    @Test
    fun `a cable that starts lifting late joins the open attempt`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f, velocityB = 0f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 100f, velocityB = 0f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 200f, velocityB = 500f, positionB = 50f)
        stream.sample(velocityA = 500f, positionA = 300f, velocityB = 500f, positionB = 150f)
        stream.sample(velocityA = 0f, positionA = 300f, velocityB = 0f, positionB = 250f)
        stream.sample(velocityA = -300f, positionA = 200f, velocityB = -300f, positionB = 150f)
        val attempt = singleAttempt()
        assertEquals(setOf(PowerCable.A, PowerCable.B), attempt.engagedCables)
        assertEquals(setOf(PowerCable.A, PowerCable.B), attempt.liftingCables)
        assertEquals(300f, attempt.romAMm)
        assertEquals(250f, attempt.romBMm)
    }

    @Test
    fun `a resting cable's jitter never joins the open attempt`() {
        workingStream()
        // A lifts; B rests but its velocity flickers above the start threshold.
        stream.sample(velocityA = 500f, positionA = 0f, velocityB = 0f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 100f, velocityB = 12f, positionB = 2f)
        stream.sample(velocityA = 500f, positionA = 200f, velocityB = -3f, positionB = 1f)
        stream.sample(velocityA = 500f, positionA = 300f, velocityB = 12f, positionB = 3f)
        stream.sample(velocityA = 500f, positionA = 400f, velocityB = 0f, positionB = 2f)
        stream.sample(velocityA = 0f, positionA = 400f, velocityB = 12f, positionB = 4f)
        // A reverses while B still reads forward: B never travelled, so it does not hold the top.
        stream.sample(velocityA = -300f, positionA = 300f, velocityB = 12f, positionB = 5f)
        val attempt = singleAttempt()
        assertEquals(setOf(PowerCable.A), attempt.engagedCables)
        assertEquals(setOf(PowerCable.A), attempt.liftingCables)
        assertEquals(400f, attempt.romAMm)
        assertEquals(5, attempt.mcp.sampleCount)
        assertNotNull(attempt.mcp.mcpWatts)
    }

    @Test
    fun `a late cable joins once it has risen 15 mm - 14 mm does not`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f, velocityB = 0f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 200f, velocityB = 500f, positionB = 14f)
        stream.sample(velocityA = 500f, positionA = 400f, velocityB = 0f, positionB = 14f)
        stream.sample(velocityA = 0f, positionA = 400f, velocityB = 0f, positionB = 14f)
        stream.sample(velocityA = -300f, positionA = 300f, velocityB = 0f, positionB = 14f)
        assertEquals(setOf(PowerCable.A), singleAttempt().engagedCables)

        stream.rest(3)
        stream.sample(velocityA = 500f, positionA = 0f, velocityB = 0f, positionB = 0f)
        stream.sample(velocityA = 500f, positionA = 200f, velocityB = 500f, positionB = 15f)
        stream.sample(velocityA = 500f, positionA = 400f, velocityB = 0f, positionB = 15f)
        stream.sample(velocityA = 0f, positionA = 400f, velocityB = 0f, positionB = 15f)
        stream.sample(velocityA = -300f, positionA = 300f, velocityB = 0f, positionB = 15f)
        assertEquals(emptyList(), drainAttempts(), "B joined, so the top waits for B to turn too")
        stream.sample(velocityA = -300f, positionA = 200f, velocityB = -300f, positionB = 0f)
        assertEquals(setOf(PowerCable.A, PowerCable.B), singleAttempt().engagedCables)
    }

    // ── Firmware ticks ─────────────────────────────────────────────────────────

    @Test
    fun `a re-read with the same tick is dropped without touching the attempt`() {
        workingStream()
        stream.lift(velocityAMmS = 500f) {
            // A re-read of the last packet: if it were averaged in, MCP would fall.
            sample(velocityA = 50f, positionA = 400f, ticks = lastTicks)
        }
        val attempt = singleAttempt()
        assertEquals(1, segmenter.staleReadsDropped)
        assertFalse(attempt.quality.stale)
        assertEquals(6, attempt.mcp.sampleCount)
        assertMcp(mcpWatts(20f, 500f), attempt)
    }

    @Test
    fun `a tick that runs backwards inside an attempt marks it stale`() {
        workingStream()
        stream.lift {
            val ticks = lastTicks
            sample(velocityA = 500f, positionA = 400f, ticks = ticks - 1)
            lastTicks = ticks
        }
        val attempt = singleAttempt()
        assertEquals(1, segmenter.staleReadsDropped)
        assertTrue(attempt.quality.stale)
        assertUnavailable(McpQualityReason.STALE_DATA, attempt)
    }

    @Test
    fun `a counter wrap is a discontinuity and not a stale read`() {
        workingStream()
        stream.lastTicks = 0xFFFF_FFF0L
        stream.lift {
            sample(velocityA = 500f, positionA = 400f, ticks = 0L)
        }
        val attempt = singleAttempt()
        assertEquals(0, segmenter.staleReadsDropped)
        assertFalse(attempt.quality.stale)
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempt)

        stream.rest(3)
        stream.lift()
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
    }

    @Test
    fun `two backward ticks in a row are stale reads and the clock keeps its order`() {
        workingStream()
        stream.lift {
            val ticks = lastTicks
            sample(velocityA = 500f, positionA = 400f, ticks = ticks - 2)
            sample(velocityA = 500f, positionA = 400f, ticks = ticks - 1)
            lastTicks = ticks
        }
        val attempt = singleAttempt()
        assertEquals(2, segmenter.staleReadsDropped)
        assertUnavailable(McpQualityReason.STALE_DATA, attempt)

        stream.lift()
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
    }

    @Test
    fun `three backward ticks in a row resync the clock to a firmware restart`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        // The firmware clock restarts from zero: every later read is older than the last one.
        stream.lastTicks = 0L
        stream.sample(velocityA = 500f, positionA = 200f)
        stream.sample(velocityA = 500f, positionA = 300f)
        assertEquals(emptyList(), drainAttempts())
        assertEquals(2, segmenter.staleReadsDropped)
        stream.sample(velocityA = 500f, positionA = 400f)
        stream.lower(romAMm = 400f, romBMm = 400f)
        val attempt = singleAttempt()
        assertEquals(2, segmenter.staleReadsDropped, "The third backward read resyncs instead")
        assertTrue(attempt.quality.stale)
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempt)

        // Live data follows the new clock rather than being dropped as stale for good.
        stream.lift()
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
        assertEquals(2, segmenter.staleReadsDropped)
    }

    // ── Holes in the stream ────────────────────────────────────────────────────

    @Test
    fun `a missing read inside an attempt is a sample gap`() {
        workingStream()
        stream.lift { missing() }
        val attempt = singleAttempt()
        assertTrue(attempt.quality.gapBefore)
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempt)
    }

    @Test
    fun `a late read inside an attempt is a sample gap`() {
        workingStream()
        stream.lift { sample(velocityA = 500f, positionA = 400f, hostGap = true) }
        assertUnavailable(McpQualityReason.SAMPLE_GAP, singleAttempt())
    }

    @Test
    fun `a rejected read inside an attempt contaminates it`() {
        workingStream()
        stream.lift { rejected() }
        val attempt = singleAttempt()
        assertTrue(attempt.quality.rejected)
        assertUnavailable(McpQualityReason.REJECTED_SAMPLE, attempt)
    }

    @Test
    fun `an attempt that starts straight after a hole is contaminated`() {
        workingStream()
        stream.lift()
        stream.missing()
        stream.lift()
        stream.lift()
        val attempts = drainAttempts()
        assertEquals(3, attempts.size)
        assertNull(attempts[0].mcp.qualityReason)
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempts[1])
        assertNull(attempts[2].mcp.qualityReason, "A rest after the hole restores trust")
    }

    @Test
    fun `a resting read after a hole restores trust before the next attempt`() {
        workingStream()
        stream.missing()
        stream.rest(1)
        stream.lift()
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
    }

    @Test
    fun `the first attempt of a stream needs a resting read first`() {
        segmenter.markWarmupComplete(stream.nowNs - 1_000_000_000L)
        stream.lift()
        assertUnavailable(McpQualityReason.SAMPLE_GAP, singleAttempt())
    }

    @Test
    fun `dropped journal reads inside an attempt report a buffer overflow`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        stream.sample(velocityA = 500f, positionA = 200f)
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = 500f, positionA = 300f)
        stream.lower(romAMm = 300f, romBMm = 300f)
        val attempt = drainAttempts(overflowed = true).single()
        assertTrue(attempt.quality.gapBefore)
        assertUnavailable(McpQualityReason.BUFFER_OVERFLOW, attempt)
    }

    @Test
    fun `an attempt that opens a slice after dropped reads is contaminated`() {
        workingStream()
        assertEquals(emptyList(), drainAttempts())
        stream.lift()
        assertUnavailable(McpQualityReason.SAMPLE_GAP, drainAttempts(overflowed = true).single())
    }

    @Test
    fun `a poll restart inside an attempt is a sample gap`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        stream.sample(velocityA = 500f, positionA = 200f)
        stream.pollEpoch = 2L
        stream.lastTicks = 0L
        stream.sample(velocityA = 500f, positionA = 300f)
        stream.lower(romAMm = 300f, romBMm = 300f)
        val attempt = singleAttempt()
        assertEquals(1L, attempt.pollEpoch, "The attempt belongs to the epoch it started in")
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempt)
        assertEquals(0, segmenter.staleReadsDropped, "Ticks restart with the new poll")
    }

    @Test
    fun `contamination reasons are reported in priority order`() {
        workingStream()
        stream.lift {
            rejected()
            missing()
        }
        assertUnavailable(McpQualityReason.SAMPLE_GAP, singleAttempt())

        stream.rest(3)
        stream.lift {
            rejected()
            val ticks = lastTicks
            sample(velocityA = 500f, positionA = 400f, ticks = ticks - 1)
            lastTicks = ticks
        }
        assertUnavailable(McpQualityReason.STALE_DATA, singleAttempt())
    }

    // ── Lost lifting phase ─────────────────────────────────────────────────────

    private fun assertTimedOut(attempt: ConcentricAttempt) {
        assertUnavailable(McpQualityReason.PHASE_UNAVAILABLE, attempt)
        assertTrue(attempt.quality.phaseUnavailable)
    }

    @Test
    fun `lifting without progress for 5 s closes the attempt as unavailable - 10 ms less does not`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 100f)
        // The last progress: a further rise of at least 15 mm.
        stream.sample(velocityA = 500f, positionA = 200f)
        // Still reading forward but getting nowhere: 499 reads, 10 ms apart.
        repeat(499) { stream.sample(velocityA = 20f, positionA = 200f) }
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = 20f, positionA = 200f)
        val attempt = singleAttempt()
        assertTimedOut(attempt)
        assertEquals(1, segmenter.attemptsTimedOut)

        // The stream must rest before the next attempt is trusted; then lifts are measured again.
        stream.lower(romAMm = 200f, romBMm = 200f)
        stream.lift()
        assertMcp(mcpWatts(20f, 500f), singleAttempt())
        assertEquals(1, segmenter.attemptsTimedOut)
    }

    @Test
    fun `an attempt that times out mid-lift lets the next one start untrusted`() {
        workingStream()
        stream.sample(velocityA = 500f, positionA = 0f)
        stream.sample(velocityA = 500f, positionA = 200f)
        repeat(499) { stream.sample(velocityA = 20f, positionA = 200f) }
        // The timeout read itself still lifts: it opens the next attempt, which has no rest before it.
        stream.sample(velocityA = 20f, positionA = 200f)
        stream.sample(velocityA = 500f, positionA = 300f)
        stream.sample(velocityA = 500f, positionA = 400f)
        stream.lower(romAMm = 400f, romBMm = 400f)
        val attempts = drainAttempts()
        assertEquals(2, attempts.size, attempts.toString())
        assertTimedOut(attempts[0])
        assertUnavailable(McpQualityReason.SAMPLE_GAP, attempts[1])
    }

    @Test
    fun `holding still at the top is not a stall`() {
        workingStream()
        listOf(0f, 100f, 200f, 300f, 400f).forEach { stream.sample(velocityA = 500f, positionA = it) }
        // A 10 s pause at the top, then the lowering.
        repeat(1_000) { stream.sample(velocityA = 0f, positionA = 400f) }
        stream.sample(velocityA = -300f, positionA = 300f)
        val attempt = singleAttempt()
        assertMcp(mcpWatts(20f, 500f), attempt)
        assertEquals(400f, attempt.romAMm)
        assertEquals(0, segmenter.attemptsTimedOut)
    }

    @Test
    fun `no attempt stays open 30 s - a hold at the top included`() {
        workingStream()
        listOf(0f, 100f, 200f, 300f, 400f).forEach { stream.sample(velocityA = 500f, positionA = it) }
        // The attempt started at the first lifting read; this is 29.99 s after it.
        repeat(2_995) { stream.sample(velocityA = 0f, positionA = 400f) }
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = 0f, positionA = 400f)
        assertTimedOut(singleAttempt())
    }

    @Test
    fun `a handle twitch that never travels times out as noise`() {
        workingStream()
        // B twitches forward and settles without ever turning clearly.
        stream.sample(velocityA = 0f, positionA = 0f, velocityB = 12f, positionB = 1f)
        repeat(499) { stream.sample(velocityA = 0f, positionA = 0f, velocityB = 0f, positionB = 1f) }
        assertEquals(emptyList(), drainAttempts())
        stream.sample(velocityA = 0f, positionA = 0f, velocityB = 0f, positionB = 1f)
        assertEquals(emptyList(), drainAttempts())
        assertEquals(1, segmenter.noiseAttemptsDropped)
        assertEquals(0, segmenter.attemptsTimedOut)

        // The next lift is its own attempt, not merged into the twitch.
        stream.rest(3, positionB = 1f)
        stream.lift()
        val attempt = singleAttempt()
        assertMcp(mcpWatts(20f, 500f), attempt)
        assertEquals(6, attempt.mcp.sampleCount)
    }

    /** One arm rises 0 → 400 mm while the other lowers 400 → 0 mm, 10 reads. */
    private fun alternate(rising: PowerCable) {
        for (i in 0 until 10) {
            val up = 400f * i / 9
            val down = 400f - up
            if (rising == PowerCable.A) {
                stream.sample(velocityA = 500f, positionA = up, velocityB = -500f, positionB = down)
            } else {
                stream.sample(velocityA = -500f, positionA = down, velocityB = 500f, positionB = up)
            }
        }
    }

    @Test
    fun `alternating single-arm lifts seal one attempt per arm`() {
        workingStream()
        listOf(0f, 100f, 200f, 300f, 400f).forEach {
            stream.sample(velocityA = 500f, positionA = it, velocityB = 0f, positionB = 0f)
        }
        // Each arm starts up from the bottom as the other starts down from the top.
        repeat(10) { alternate(if (it % 2 == 0) PowerCable.B else PowerCable.A) }
        val attempts = drainAttempts()
        assertEquals(10, attempts.size, "The last arm's lift is still open")
        attempts.forEachIndexed { i, attempt ->
            assertEquals(setOf(if (i % 2 == 0) PowerCable.A else PowerCable.B), attempt.engagedCables)
            assertMcp(mcpWatts(20f, 500f, 20f, 0f), attempt)
        }
        assertEquals(0, segmenter.attemptsTimedOut)
    }

    /** A cable on a 20-read cycle: 12 reads up 0 → 400 mm, then 8 reads down. */
    private fun cycle(phase: Int): Pair<Float, Float> {
        val t = phase % 20
        return if (t < 12) 400f * t / 11 to 500f else 400f * (20 - t) / 9 to -500f
    }

    @Test
    fun `overlapping arms that never turn together time out and are never measured`() {
        workingStream()
        // Each arm starts up two reads before the other reaches its top: never both lowering.
        for (read in 0 until 1_600) {
            val (positionA, velocityA) = cycle(read)
            val (positionB, velocityB) = if (read < 10) 0f to 0f else cycle(read - 10)
            stream.sample(velocityA = velocityA, positionA = positionA, velocityB = velocityB, positionB = positionB)
        }
        val attempts = drainAttempts()
        assertTrue(attempts.isNotEmpty(), "The merged attempt cannot stay open forever")
        assertTimedOut(attempts.first())
        attempts.forEach { assertNull(it.mcp.mcpWatts, "No loss is ever measured from merged lifts: $it") }
        assertEquals(attempts.size, segmenter.attemptsTimedOut)

        // Once the arms rest, lifts are measured again.
        stream.rest(3)
        stream.lift()
        val after = drainAttempts()
        assertMcp(mcpWatts(20f, 500f), after.last())
    }

    // ── Warm-up boundary ───────────────────────────────────────────────────────

    /** Phase of one lift that starts [offsetMs] after (negative: before) the warm-up mark. */
    private fun phaseOfLiftStartingAt(offsetMs: Long): AttemptPhase {
        val boundarySegmenter = ConcentricAttemptSegmenter()
        val boundaryStream = MonitorStreamBuilder()
        boundaryStream.rest(30)
        val liftStartNs = boundaryStream.nowNs + 10 * MonitorStreamBuilder.NANOS_PER_MS
        boundarySegmenter.markWarmupComplete(liftStartNs - offsetMs * MonitorStreamBuilder.NANOS_PER_MS)
        boundaryStream.lift()
        val attempt = boundarySegmenter.accept(boundaryStream.drain()).single()
        assertEquals(liftStartNs, attempt.startHostNs)
        return attempt.phase
    }

    @Test
    fun `attempts are classified against the observed warm-up end with a 150 ms margin`() {
        assertEquals(AttemptPhase.WARMUP, phaseOfLiftStartingAt(-200))
        assertEquals(AttemptPhase.WARMUP, phaseOfLiftStartingAt(-150), "Exactly the margin before is warm-up")
        assertEquals(AttemptPhase.UNCERTAIN, phaseOfLiftStartingAt(-149))
        assertEquals(AttemptPhase.UNCERTAIN, phaseOfLiftStartingAt(-100))
        assertEquals(AttemptPhase.UNCERTAIN, phaseOfLiftStartingAt(0))
        assertEquals(AttemptPhase.UNCERTAIN, phaseOfLiftStartingAt(100))
        assertEquals(AttemptPhase.UNCERTAIN, phaseOfLiftStartingAt(149))
        assertEquals(AttemptPhase.WORKING, phaseOfLiftStartingAt(150), "Exactly the margin after is working")
        assertEquals(AttemptPhase.WORKING, phaseOfLiftStartingAt(1_000))
    }

    @Test
    fun `attempts before any warm-up mark are warm-up attempts`() {
        stream.rest(20)
        stream.lift()
        val attempt = singleAttempt()
        assertEquals(AttemptPhase.WARMUP, attempt.phase)
        assertNull(segmenter.warmupObservedAtNs)
        assertNotNull(attempt.mcp.mcpWatts, "Warm-up attempts are still measured")
    }

    @Test
    fun `only the first warm-up observation counts`() {
        segmenter.markWarmupComplete(5L)
        segmenter.markWarmupComplete(9_000_000_000L)
        assertEquals(5L, segmenter.warmupObservedAtNs)
    }

    @Test
    fun `reset clears the stream state for the next set`() {
        workingStream()
        stream.lift { sample(velocityA = 50f, positionA = 400f, ticks = lastTicks) }
        stream.lift(romAMm = 30f)
        assertEquals(1, drainAttempts().size)
        assertEquals(1, segmenter.staleReadsDropped)
        assertEquals(1, segmenter.noiseAttemptsDropped)

        segmenter.reset()
        assertNull(segmenter.warmupObservedAtNs)
        assertEquals(0, segmenter.staleReadsDropped)
        assertEquals(0, segmenter.noiseAttemptsDropped)
        // A new set may restart the firmware ticks lower without being stale.
        stream.lastTicks = 0L
        stream.rest(3)
        stream.lift()
        val attempt = singleAttempt()
        assertEquals(AttemptPhase.WARMUP, attempt.phase, "No warm-up mark yet for the new set")
        assertMcp(mcpWatts(20f, 500f), attempt)
    }
}
