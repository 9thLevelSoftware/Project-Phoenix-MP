package com.devil.phoenixproject.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import co.touchlab.kermit.Logger
import com.devil.phoenixproject.domain.model.generateUUID
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerViewController

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
@Composable
internal actual fun StrongExportSaver(fileName: String, content: String, json: Boolean, ownsOutput: () -> Boolean, onSaved: (Boolean) -> Unit) {
    val temp = remember { ExportTempFileHolder() }
    val log = remember { Logger.withTag("StrongExportSaver") }
    val delegate = remember {
        DocumentPickerDelegate(onDocumentPicked = { url -> temp.cleanup(); onSaved(url != null) },
            onCancelled = { temp.cleanup(); onSaved(false) }, log = log, kind = DocumentPickerKind.File)
    }
    val presented = remember { arrayOfNulls<UIDocumentPickerViewController>(1) }
    DisposableEffect(Unit) {
        onDispose {
            presented[0]?.takeIf { it.presentingViewController != null }?.dismissViewControllerAnimated(false, null)
            temp.cleanup()
        }
    }
    LaunchedEffect(Unit) {
        if (!ownsOutput()) return@LaunchedEffect
        val stagedName = "${generateUUID()}_$fileName"
        var handedOff = false
        try {
            val path = withContext(Dispatchers.Default) { writeUtf8TempFile(stagedName, content) }
            if (path == null) { onSaved(false); return@LaunchedEffect }
            if (!ownsOutput()) return@LaunchedEffect
            temp.replaceWith(path)
            val picker = UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(path)), asCopy = true)
            presented[0] = picker
            presentDocumentPicker(picker, delegate, log)
            handedOff = true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            onSaved(false)
        } finally {
            // Includes cancellation during staging, before the holder acquired the path.
            if (!handedOff) NSFileManager.defaultManager.removeItemAtPath("${NSTemporaryDirectory()}$stagedName", null)
        }
    }
}
