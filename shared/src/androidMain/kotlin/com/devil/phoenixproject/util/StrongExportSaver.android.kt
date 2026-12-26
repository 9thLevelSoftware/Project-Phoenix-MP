package com.devil.phoenixproject.util

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun StrongExportSaver(fileName: String, content: String, json: Boolean, ownsOutput: () -> Boolean, onSaved: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contract = remember(json) { ActivityResultContracts.CreateDocument(if (json) "application/json" else "text/csv") }
    val launcher = rememberLauncherForActivityResult(contract) { uri ->
        if (ownsOutput()) scope.launch {
            val saved = uri != null && withContext(Dispatchers.IO) {
                ownsOutput() && saveFilePickerCreatedDocument(context, uri, content) != null
            }
            onSaved(saved)
        }
    }
    LaunchedEffect(Unit) {
        if (ownsOutput()) {
            try { launcher.launch(fileName) } catch (e: android.content.ActivityNotFoundException) { onSaved(false) }
        }
    }
}
