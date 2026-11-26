package com.example.first_cafe_pos_saiful.terminal

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.RemoteException
import com.devsstream.terminal.LegacyCardTerminal

/**
 * Hosts the unchanged [LegacyCardTerminal] in its own process (":terminal", see the manifest).
 * A real card terminal is a separate device: if the POS app process dies mid-payment, the terminal still knows
 * what it charged. Running it in another process keeps that property on a single phone, so process-death
 * recovery (queryStatus) gets the real answer.
 */
class TerminalService : Service() {
    private val binder = object : ICardTerminal.Stub() {
        override fun charge(amountPoisha: Long, ref: String, cb: ICardCallback) {
            terminal.charge(amountPoisha, ref, object : LegacyCardTerminal.Callback {
                override fun onApproved(authCode: String) = deliver { cb.onApproved(authCode) }
                override fun onDeclined(reason: String) = deliver { cb.onDeclined(reason) }
            })
        }

        override fun queryStatus(ref: String): String = terminal.queryStatus(ref)
        override fun attempts(ref: String): Int = terminal.attempts(ref)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /** If the POS process died, the callback is simply lost - exactly the case queryStatus exists for. */
    private inline fun deliver(block: () -> Unit) {
        try { block() } catch (_: RemoteException) { }
    }

    companion object {
        /** One terminal per terminal process. */
        private val terminal = LegacyCardTerminal()
    }
}
