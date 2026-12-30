package com.devil.phoenixproject.di

import com.devil.phoenixproject.presentation.manager.OldSchoolFastLoadPolicy
import kotlin.test.Test
import kotlin.test.assertFalse
import org.koin.dsl.koinApplication

/** Issue #1521: Fast load stays off on tvOS. Resolves only the policy, so no other platform service is built. */
class OldSchoolFastLoadPolicyTvosWiringTest {
    @Test
    fun tvosGraphResolvesTheExpectedFastLoadPolicy() {
        val koin = koinApplication { modules(platformModule) }.koin
        assertFalse(koin.get<OldSchoolFastLoadPolicy>().enabled)
    }
}
