package com.devil.phoenixproject.util

import androidx.compose.runtime.Composable

/** Check the request again at the native handoff, not only during composition. */
@Composable
internal expect fun StrongExportSaver(fileName: String, content: String, json: Boolean, ownsOutput: () -> Boolean, onSaved: (Boolean) -> Unit)
