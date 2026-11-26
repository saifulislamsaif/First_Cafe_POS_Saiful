package com.example.first_cafe_pos_saiful.terminal

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import com.devsstream.terminal.LegacyCardTerminal
import com.example.cafepos.core.payment.CardTerminal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * [CardTerminal] backed by [TerminalService] over AIDL. Calls block briefly (binder) and must not run on the main
 * thread; [com.example.cafepos.core.payment.CardPaymentGateway] always calls from Dispatchers.IO.
 */
class RemoteCardTerminal(private val context: Context) : CardTerminal {
    @Volatile private var service: ICardTerminal? = null
    @Volatile private var latch = CountDownLatch(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = ICardTerminal.Stub.asInterface(binder)
            latch.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Terminal process died; BIND_AUTO_CREATE restarts it and onServiceConnected fires again.
            service = null
            latch = CountDownLatch(1)
        }
    }

    /** Starts binding early (from Application.onCreate) so the first payment doesn't wait. */
    fun bind() {
        context.bindService(Intent(context, TerminalService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    private fun awaitService(): ICardTerminal {
        service?.let { return it }
        check(Looper.myLooper() != Looper.getMainLooper()) { "Terminal calls must not run on the main thread" }
        if (!latch.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) error("Card terminal not reachable")
        return service ?: error("Card terminal disconnected")
    }

    override fun charge(amountPoisha: Long, ref: String, callback: LegacyCardTerminal.Callback) {
        awaitService().charge(amountPoisha, ref, object : ICardCallback.Stub() {
            override fun onApproved(authCode: String) = callback.onApproved(authCode)
            override fun onDeclined(reason: String) = callback.onDeclined(reason)
        })
    }

    override fun queryStatus(ref: String): String = awaitService().queryStatus(ref)
    override fun attempts(ref: String): Int = awaitService().attempts(ref)

    private companion object {
        const val BIND_TIMEOUT_SECONDS = 5L
    }
}
