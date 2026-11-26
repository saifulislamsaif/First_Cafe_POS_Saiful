package com.example.first_cafe_pos_saiful

import com.example.first_cafe_pos_saiful.terminal.ICardCallback
import com.example.first_cafe_pos_saiful.terminal.ICardTerminal
import com.example.first_cafe_pos_saiful.terminal.TerminalService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The AIDL terminal service exposes the unchanged LegacyCardTerminal contract. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalServiceTest {
    private val service = Robolectric.buildService(TerminalService::class.java).create().get()
    private val terminal = ICardTerminal.Stub.asInterface(service.onBind(null))

    @Test fun `approved callback, status and attempts go through the binder`() {
        val ref = UUID.randomUUID().toString()
        val latch = CountDownLatch(1)
        var auth: String? = null
        terminal.charge(60_000, ref, object : ICardCallback.Stub() {
            override fun onApproved(authCode: String) { auth = authCode; latch.countDown() }
            override fun onDeclined(reason: String) = Unit
        })
        assertEquals(true, latch.await(5, TimeUnit.SECONDS))
        assertEquals("AUTH-" + Math.abs(ref.hashCode() % 100000), auth)
        assertEquals("APPROVED", terminal.queryStatus(ref))
        assertEquals(1, terminal.attempts(ref))
    }

    @Test fun `unknown ref is NOT_FOUND and query never charges`() {
        assertEquals("NOT_FOUND", terminal.queryStatus("nope"))
        assertEquals(0, terminal.attempts("nope"))
    }

    @Test fun `terminal state outlives a client - a second binding sees the same charge`() {
        val ref = UUID.randomUUID().toString()
        terminal.charge(107_700, ref, object : ICardCallback.Stub() {
            override fun onApproved(authCode: String) = Unit
            override fun onDeclined(reason: String) = Unit
        })
        val other = ICardTerminal.Stub.asInterface(Robolectric.buildService(TerminalService::class.java).create().get().onBind(null))
        assertEquals("APPROVED", other.queryStatus(ref))
        assertEquals(1, other.attempts(ref))
    }
}
