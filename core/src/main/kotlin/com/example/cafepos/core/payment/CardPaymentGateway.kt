package com.example.cafepos.core.payment

import com.devsstream.terminal.LegacyCardTerminal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

sealed interface CardResult {
    data class Approved(val authCode: String?) : CardResult
    data class Declined(val reason: String) : CardResult
    data class Unknown(val reason: String) : CardResult
}

/**
 * Coroutine wrapper around the [LegacyCardTerminal] contract (C2):
 * - callback once: the deferred completes, we return its result.
 * - callback twice: CompletableDeferred.complete() only succeeds once; the second call is ignored (counted for logs).
 * - no callback within [timeoutMillis]: ask queryStatus(ref) - never charge() again - and map it.
 * - caller cancelled: we stop waiting; a late callback completes a deferred nobody awaits (harmless). The caller
 *   must have persisted the ref before calling, so the outcome is recovered later with [queryStatus].
 *
 * This class NEVER retries charge(). One call to [charge] = at most one terminal charge for that ref.
 */
class CardPaymentGateway(
    private val terminal: CardTerminal,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
    constructor(legacy: LegacyCardTerminal, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) : this(LocalCardTerminal(legacy), timeoutMillis)

    /** Number of callbacks the terminal delivered after the first one (diagnostics/tests). */
    val ignoredDuplicateCallbacks = AtomicInteger(0)

    suspend fun charge(amountPoisha: Long, ref: String): CardResult {
        require(amountPoisha > 0) { "amount must be positive" }
        val result = CompletableDeferred<CardResult>()
        val callback = object : LegacyCardTerminal.Callback {
            override fun onApproved(authCode: String) {
                if (!result.complete(CardResult.Approved(authCode))) ignoredDuplicateCallbacks.incrementAndGet()
            }

            override fun onDeclined(reason: String) {
                if (!result.complete(CardResult.Declined(reason))) ignoredDuplicateCallbacks.incrementAndGet()
            }
        }
        try {
            withContext(Dispatchers.IO) { terminal.charge(amountPoisha, ref, callback) }
        } catch (e: Exception) {
            // We cannot know whether the request reached the terminal: ask, never re-send.
            return queryStatus(ref)
        }
        return withTimeoutOrNull(timeoutMillis) { result.await() } ?: queryStatus(ref)
    }

    /** Never charges. APPROVED/DECLINED are final; NOT_FOUND (or an unreachable terminal) is Unknown. */
    suspend fun queryStatus(ref: String): CardResult {
        val status = try {
            withContext(Dispatchers.IO) { terminal.queryStatus(ref) }
        } catch (e: Exception) {
            return CardResult.Unknown("TERMINAL_UNREACHABLE: ${e.message}")
        }
        return when (status) {
            "APPROVED" -> CardResult.Approved(authCode = null)
            "DECLINED" -> CardResult.Declined("DECLINED")
            "NOT_FOUND" -> CardResult.Unknown("NOT_FOUND")
            else -> CardResult.Unknown(status)
        }
    }

    /** How many times charge() reached the terminal for [ref] (null if the terminal can't be asked). */
    suspend fun terminalAttempts(ref: String): Int? =
        runCatching { withContext(Dispatchers.IO) { terminal.attempts(ref) } }.getOrNull()

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 15_000L
    }
}
