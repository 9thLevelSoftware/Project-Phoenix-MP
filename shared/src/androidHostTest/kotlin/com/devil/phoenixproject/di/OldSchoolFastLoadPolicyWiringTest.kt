package com.devil.phoenixproject.di

import com.devil.phoenixproject.presentation.manager.OldSchoolFastLoadPolicy
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.koin.dsl.koinApplication
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Production policy for Old School Fast load (issue #1521 phase 2): the Android phone graph
 * resolves an enabled policy. The policy is a lazily resolved singleton, so resolving only this
 * type builds no other platform service.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OldSchoolFastLoadPolicyWiringTest {
    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun androidPhoneGraphResolvesEnabledFastLoadPolicy() {
        val koin = koinApplication { modules(platformModule) }.koin
        assertTrue(koin.get<OldSchoolFastLoadPolicy>().enabled)
    }
}
