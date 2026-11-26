package com.example.cafepos.core.payment

import com.devsstream.terminal.LegacyCardTerminal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

sealed interface CardResult {
    data class Approved(val authCode: String?) : CardResult
    data class Declined(val reason: String) : CardResult
    data class Unknown(val reason: String) : CardResult
}

/**
 * Coroutine wrapper around [LegacyCardTerminal] (C2):
 * - callback once: the deferred completes, we return its result.
 * - callback twice: CompletableDeferred.complete() only succeeds once; the second call is ignored (counted for logs).
 * - no callback within [timeoutMillis]: ask queryStatus(ref) - never charge() again - and map it.
 * - caller cancelled: we stop waiting; a late callback completes a deferred nobody awaits (harmless). The caller
 *   must have persisted the ref before calling, so the outcome is recovered later with [queryStatus].
 *
 * This class NEVER retries charge(). One call to [charge] = exactly one terminal charge for that ref.
 */
class CardPaymentGateway(
    private val terminal: LegacyCardTerminal,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
    /** Number of callbacks the terminal delivered after the first one (diagnostics/tests). */
    val ignoredDuplicateCallbacks = AtomicInteger(0)

    suspend fun charge(amountPoisha: Long, ref: String): CardResult {
        require(amountPoisha > 0) { "amount must be positive" }
        val result = CompletableDeferred<CardResult>()
        terminal.charge(amountPoisha, ref, object : LegacyCardTerminal.Callback {
            override fun onApproved(authCode: String) {
                if (!result.complete(CardResult.Approved(authCode))) ignoredDuplicateCallbacks.incrementAndGet()
            }

            override fun onDeclined(reason: String) {
                if (!result.complete(CardResult.Declined(reason))) ignoredDuplicateCallbacks.incrementAndGet()
            }
        })
        return withTimeoutOrNull(timeoutMillis) { result.await() } ?: queryStatus(ref)
    }

    /** Never charges. APPROVED/DECLINED are final; NOT_FOUND means the terminal has no charge for this ref. */
    fun queryStatus(ref: String): CardResult = when (val s = terminal.queryStatus(ref)) {
        "APPROVED" -> CardResult.Approved(authCode = null)
        "DECLINED" -> CardResult.Declined("DECLINED")
        "NOT_FOUND" -> CardResult.Unknown("NOT_FOUND")
        else -> CardResult.Unknown(s)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 15_000L
    }
}
