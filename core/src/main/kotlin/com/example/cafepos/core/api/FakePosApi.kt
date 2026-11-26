package com.example.cafepos.core.api

import com.example.cafepos.core.catalog.PosJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

fun interface NetworkStatus {
    fun isOnline(): Boolean
}

/** Kinds of failure a test can force on the next calls. */
enum class ForcedFailure {
    /** IOException before the request reaches the server. */
    IO_BEFORE_SAVE,
    /** postOrder only: the order is saved, then HTTP 500 is returned. */
    HTTP_500_AFTER_SAVE,
    /** postOrder only: the order is saved, then the response is lost (like the app being killed before reading it). */
    RESPONSE_LOST_AFTER_SAVE,
}

/** Test hooks (Appendix C). */
interface FakeServerControls {
    var randomFailuresEnabled: Boolean
    var simulateOffline: Boolean
    fun forceFailures(count: Int, kind: ForcedFailure = ForcedFailure.IO_BEFORE_SAVE)
    fun clearForcedFailures()
    fun setServerTime(epochMillis: Long)
    fun serverNow(): Long
    fun setCatalogVersion(version: Int)
    fun catalogVersion(): Int
    fun storedOrders(): List<StoredServerOrder>
    val events: SharedFlow<ServerOrderEvent>
}

/**
 * In-memory fake backend (Appendix C):
 * - latency 300-2000 ms on every call
 * - 20% of calls throw IOException; a further 10% of postOrder calls save the order then return HTTP 500
 * - postOrder is idempotent on clientOrderId
 * - its own clock, 150 s ahead, unaffected by the phone's clock
 */
class FakePosApi(
    private val store: FakeServerStore,
    private val clock: FakeServerClock,
    private val random: Random = Random.Default,
    private val network: NetworkStatus = NetworkStatus { true },
    private val latencyMillis: LongRange = 300L..2_000L,
    randomFailures: Boolean = true,
) : PosApi, FakeServerControls {

    /** Guards [store]; critical sections never suspend. */
    private val lock = Any()
    private val forced = ArrayDeque<ForcedFailure>()
    private val _events = MutableSharedFlow<ServerOrderEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<ServerOrderEvent> = _events.asSharedFlow()

    @Volatile override var randomFailuresEnabled: Boolean = randomFailures
    @Volatile override var simulateOffline: Boolean = false

    /** Calls that actually reached postOrder's save step (for tests). */
    val postOrderCalls = AtomicInteger(0)

    override suspend fun getCatalog(): CatalogResponse {
        delay(randomLatency())
        failIfOffline()
        val failure = nextFailure(isPost = false)
        if (failure != null) throw IOException("Simulated network failure (getCatalog)")
        val version = synchronized(lock) { store.load().catalogVersion }
        return CatalogResponse(FakeCatalogData.forVersion(version), clock.now())
    }

    override suspend fun postOrder(order: OrderDto): PostOrderResponse {
        delay(randomLatency())
        failIfOffline()
        val failure = nextFailure(isPost = true)
        if (failure == ForcedFailure.IO_BEFORE_SAVE) throw IOException("Simulated network failure (postOrder)")

        val body = PosJson.encodeToString(OrderDto.serializer(), order) // what would go over the wire
        val response = synchronized(lock) {
            postOrderCalls.incrementAndGet()
            val state = store.load()
            val existing = state.orders.firstOrNull { it.clientOrderId == order.clientOrderId }
            if (existing != null) {
                PostOrderResponse(existing.serverOrderNo, clock.now(), duplicate = true)
            } else {
                val now = clock.now()
                val serverNo = "S-" + state.nextOrderNo.toString().padStart(6, '0')
                val stored = StoredServerOrder(order.clientOrderId, serverNo, order.receiptNo, now, body)
                store.save(state.copy(nextOrderNo = state.nextOrderNo + 1, orders = state.orders + stored))
                _events.tryEmit(ServerOrderEvent(order.clientOrderId, serverNo, order.receiptNo, now))
                PostOrderResponse(serverNo, now, duplicate = false)
            }
        }
        when (failure) {
            ForcedFailure.HTTP_500_AFTER_SAVE -> throw HttpException(500, "Internal Server Error (order was saved)")
            ForcedFailure.RESPONSE_LOST_AFTER_SAVE -> throw IOException("Connection reset before the response was read")
            else -> return response
        }
    }

    private fun failIfOffline() {
        if (simulateOffline || !network.isOnline()) throw IOException("No network")
    }

    private fun randomLatency(): Long =
        if (latencyMillis.first >= latencyMillis.last) latencyMillis.first else random.nextLong(latencyMillis.first, latencyMillis.last + 1)

    private fun nextFailure(isPost: Boolean): ForcedFailure? {
        synchronized(forced) {
            if (forced.isNotEmpty()) {
                val f = forced.first()
                if (isPost || f == ForcedFailure.IO_BEFORE_SAVE) return forced.removeFirst()
            }
        }
        if (!randomFailuresEnabled) return null
        val r = random.nextDouble()
        return when {
            r < 0.20 -> ForcedFailure.IO_BEFORE_SAVE
            isPost && r < 0.30 -> ForcedFailure.HTTP_500_AFTER_SAVE
            else -> null
        }
    }

    // ---- test hooks ----
    override fun forceFailures(count: Int, kind: ForcedFailure) {
        synchronized(forced) { repeat(count) { forced.addLast(kind) } }
    }

    override fun clearForcedFailures() {
        synchronized(forced) { forced.clear() }
    }

    override fun setServerTime(epochMillis: Long) = clock.set(epochMillis)
    override fun serverNow(): Long = clock.now()

    override fun setCatalogVersion(version: Int) {
        require(version in FakeCatalogData.VERSIONS) { "Unknown catalog version $version" }
        synchronized(lock) { store.save(store.load().copy(catalogVersion = version)) }
    }

    override fun catalogVersion(): Int = synchronized(lock) { store.load().catalogVersion }
    override fun storedOrders(): List<StoredServerOrder> = synchronized(lock) { store.load().orders }
}
