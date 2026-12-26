package com.devil.phoenixproject.util

/** One request's private cache file. The preparing coroutine owns its lifetime. */
class PreparedHistoryCsv internal constructor(
    internal val path: String,
    private val present: (isCurrent: () -> Boolean) -> Boolean,
    private val discard: () -> Unit,
) {
    private var pending = true

    /** Main thread only. The presenter must check ownership at the synchronous OS call. */
    internal fun shareIfCurrent(isCurrent: () -> Boolean): Boolean {
        if (!pending || !isCurrent() || !present(isCurrent)) return false
        pending = false // The recipient may still need to open the file after handoff.
        return true
    }

    internal fun discardIfUnshared() {
        if (pending) {
            discard()
            pending = false
        }
    }
}