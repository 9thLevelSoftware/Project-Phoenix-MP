@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package com.devil.phoenixproject.data.local

import co.touchlab.sqliter.DatabaseFileContext
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.OsFamily
import kotlin.native.Platform
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * Apple TV lets an app write only to Caches and tmp; the simulator does not enforce that.
 * iOS keeps `null` (SQLiter's Application Support default) so installed databases stay put.
 * tvOS may purge Caches between launches: see PlatformModule.tvos.kt.
 */
internal val phoenixDatabaseBasePath: String? by lazy {
    if (Platform.osFamily != OsFamily.TVOS) return@lazy null
    val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
    "$caches/databases".also { directory ->
        check(NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)) {
            "Could not create the tvOS database directory"
        }
    }
}

internal fun phoenixDatabasePath(name: String): String =
    DatabaseFileContext.databasePath(name, phoenixDatabaseBasePath)
