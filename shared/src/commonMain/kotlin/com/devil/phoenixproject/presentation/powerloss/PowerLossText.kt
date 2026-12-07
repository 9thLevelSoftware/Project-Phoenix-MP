package com.devil.phoenixproject.presentation.powerloss

/**
 * Issue #1392 — localizable power-loss copy as data.
 *
 * Shared presentation state never holds English: it holds a [PowerLossCopy] key with its
 * arguments, and the phone UI resolves it against the string resources of the current locale.
 * Arguments are numbers, plain identifiers (cable letters) or nested [PowerLossText].
 */
sealed interface PowerLossText {
    data class Resource(val copy: PowerLossCopy, val args: List<Any> = emptyList()) : PowerLossText

    /** Parts shown on one line, joined by [separator] (the design system's " • " by default). */
    data class Joined(val parts: List<PowerLossText>, val separator: String = BULLET) : PowerLossText

    companion object {
        const val BULLET: String = " • "
        const val LIST: String = ", "
    }
}

/** This copy entry with [args] (Int, String or nested [PowerLossText]). */
fun PowerLossCopy.text(vararg args: Any): PowerLossText = PowerLossText.Resource(this, args.toList())

/** One line of [parts] joined by " • ". */
fun joined(vararg parts: PowerLossText): PowerLossText = PowerLossText.Joined(parts.toList())
