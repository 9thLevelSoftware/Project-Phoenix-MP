package com.devil.phoenixproject.data.telemetry

import com.devil.phoenixproject.util.DeviceInfo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSBundle
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

/** Sends traces to `OTEL_TRACES_ENDPOINT` from Info.plist (set in the ignored `Telemetry.xcconfig`); inert when blank. */
internal fun installIosTracing() {
    val bundle = NSBundle.mainBundle
    val config = OtlpTracesConfig.from((bundle.objectForInfoDictionaryKey("OTEL_TRACES_ENDPOINT") as? String).orEmpty()) ?: return
    val device = UIDevice.currentDevice
    Tracing.install(
        OtlpHttpExporter(
            config,
            resource = mapOf(
                "service.name" to "phoenix-ios",
                "service.version" to DeviceInfo.appVersionName,
                "app.build" to (bundle.objectForInfoDictionaryKey("CFBundleVersion") as? String).orEmpty(),
                "device.model.identifier" to modelIdentifier(),
                "os.name" to device.systemName,
                "os.version" to device.systemVersion,
            ),
        ),
    )
}

/** "iPhone16,1"; UIDevice only says "iPhone". */
@OptIn(ExperimentalForeignApi::class)
private fun modelIdentifier(): String = memScoped {
    val info = alloc<utsname>()
    uname(info.ptr)
    info.machine.toKString()
}
