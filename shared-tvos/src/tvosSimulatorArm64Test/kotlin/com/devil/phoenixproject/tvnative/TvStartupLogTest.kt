package com.devil.phoenixproject.tvnative

import com.devil.phoenixproject.logTvStartup
import kotlin.test.Test

class TvStartupLogTest {
    // The production default. TvAppBridgeBoundaryTest injects its own sink, so nothing else runs it.
    @Test
    fun startupFailureLogAcceptsKotlinStringsAndFormatCharacters() {
        logTvStartup("tvOS dependency startup: code=PROBE, support=none, presence=100% %@ %s")
    }
}
