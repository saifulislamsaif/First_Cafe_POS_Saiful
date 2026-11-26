package com.example.cafepos.core.payment

import com.devsstream.terminal.LegacyCardTerminal

/**
 * The terminal as the app sees it. Same contract as [LegacyCardTerminal]; it exists so the terminal can live
 * outside the app process (a real terminal is a separate device that outlives our process).
 */
interface CardTerminal {
    fun charge(amountPoisha: Long, ref: String, callback: LegacyCardTerminal.Callback)
    fun queryStatus(ref: String): String
    fun attempts(ref: String): Int
}

/** In-process adapter: used by JVM tests and by the terminal service itself. */
class LocalCardTerminal(private val terminal: LegacyCardTerminal = LegacyCardTerminal()) : CardTerminal {
    override fun charge(amountPoisha: Long, ref: String, callback: LegacyCardTerminal.Callback) = terminal.charge(amountPoisha, ref, callback)
    override fun queryStatus(ref: String): String = terminal.queryStatus(ref)
    override fun attempts(ref: String): Int = terminal.attempts(ref)
}
