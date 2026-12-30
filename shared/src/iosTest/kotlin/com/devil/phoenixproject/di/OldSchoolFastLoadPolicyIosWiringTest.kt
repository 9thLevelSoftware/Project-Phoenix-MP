package com.devil.phoenixproject.di

import com.devil.phoenixproject.presentation.manager.OldSchoolFastLoadPolicy
import kotlin.test.Test
import kotlin.test.assertTrue
import org.koin.dsl.koinApplication

/** Issue #1521: the iOS phone graph offers Fast load. Resolves only the policy, so no other platform service is built. */
class OldSchoolFastLoadPolicyIosWiringTest {
    @Test
    fun iosPhoneGraphResolvesTheExpectedFastLoadPolicy() {
        val koin = koinApplication { modules(platformModule) }.koin
        assertTrue(koin.get<OldSchoolFastLoadPolicy>().enabled)
    }
}
