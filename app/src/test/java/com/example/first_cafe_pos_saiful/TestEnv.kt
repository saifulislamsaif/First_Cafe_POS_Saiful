package com.example.first_cafe_pos_saiful

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.devsstream.terminal.LegacyCardTerminal
import com.example.cafepos.core.api.CatalogResponse
import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.api.FakePosApi
import com.example.cafepos.core.api.FakeServerClock
import com.example.cafepos.core.api.InMemoryFakeServerStore
import com.example.cafepos.core.api.OrderDto
import com.example.cafepos.core.api.PosApi
import com.example.cafepos.core.api.PostOrderResponse
import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.catalog.Product
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.payment.CardPaymentGateway
import com.example.cafepos.core.payment.LocalCardTerminal
import com.example.cafepos.core.pricing.CartLine
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.InMemoryTimeAnchorStore
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.db.CatalogCacheEntity
import com.example.first_cafe_pos_saiful.data.db.PosDatabase
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.CheckoutRepository
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import com.example.first_cafe_pos_saiful.data.repo.Seeder
import com.example.first_cafe_pos_saiful.data.repo.SummaryRepository
import com.example.first_cafe_pos_saiful.payment.PaymentCoordinator
import com.example.first_cafe_pos_saiful.sync.OrderSyncer
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class TestDeviceClock(var wall: Long, var elapsed: Long = 5_000_000, var boot: String = "boot-1") : DeviceClock {
    override fun wallTime() = wall
    override fun elapsedRealtime() = elapsed
    override fun bootId() = boot
}

class CountingScheduler : SyncScheduler {
    val count = AtomicInteger(0)
    override fun enqueue() { count.incrementAndGet() }
}

/** Records every postOrder response (to assert duplicate = true). */
class RecordingApi(private val delegate: PosApi) : PosApi {
    val responses: MutableList<PostOrderResponse> = Collections.synchronizedList(mutableListOf())
    override suspend fun getCatalog(): CatalogResponse = delegate.getCatalog()
    override suspend fun postOrder(order: OrderDto): PostOrderResponse = delegate.postOrder(order).also { responses += it }
}

fun dhaka(text: String): Long = LocalDateTime.parse(text).atZone(ZoneId.of("Asia/Dhaka")).toInstant().toEpochMilli()

/**
 * Wires the real classes by hand (what Hilt does in the app), with an in-memory Room DB, the unchanged
 * LegacyCardTerminal, and the fake API with latency 0 and random failures off (failures are forced per test).
 */
class TestEnv(
    serverTime: Long = dhaka("2026-11-20T15:30"),
    val terminal: LegacyCardTerminal = LegacyCardTerminal(),
    val db: PosDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PosDatabase::class.java)
        .allowMainThreadQueries().build(),
    cardTimeoutMillis: Long = CardPaymentGateway.DEFAULT_TIMEOUT_MILLIS,
) {
    val device = TestDeviceClock(wall = serverTime - 150_000)
    val serverClock = FakeServerClock(device, InMemoryTimeAnchorStore())
    val fakeApi = FakePosApi(InMemoryFakeServerStore(), serverClock, Random(1), latencyMillis = 0L..0L, randomFailures = false)
    val api = RecordingApi(fakeApi)
    val timeKeeper = ServerTimeKeeper(device, InMemoryTimeAnchorStore())
    val scheduler = CountingScheduler()
    val gateway = CardPaymentGateway(LocalCardTerminal(terminal), cardTimeoutMillis)
    var appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val catalogs = CatalogRepository(api, db.catalogDao(), timeKeeper, device)
    val checkout = CheckoutRepository(db, db.checkoutDao(), db.orderDao())
    val orders = OrderRepository(db.orderDao(), scheduler)
    val summaries = SummaryRepository(db.orderDao())
    val seeder = Seeder(checkout, db.orderDao())
    var coordinator = newCoordinator()
    val syncer = OrderSyncer(api, db.orderDao(), orders, timeKeeper, device)

    init {
        serverClock.set(serverTime)
    }

    fun newCoordinator() = PaymentCoordinator(checkout, db.checkoutDao(), catalogs, gateway, timeKeeper, scheduler, appScope)

    /** Simulates process death: in-flight coroutines die, a new process builds new singletons on the same DB. */
    fun killProcess() {
        appScope.cancel()
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        coordinator = newCoordinator()
    }

    /** Loads the catalog through the API (this also anchors server time). */
    suspend fun loadCatalog(): Catalog = catalogs.refresh()

    /** A one-product catalog with no VAT/promotions, so the payable equals [price] exactly (card test amounts). */
    suspend fun useSingleItemCatalog(price: Long) {
        val catalog = FakeCatalogData.v1.copy(
            version = 99, vatBasisPoints = 0, promotions = emptyList(), orderDiscounts = emptyList(),
            products = listOf(Product("item", "Test item", "FOOD", price)),
        )
        loadCatalog() // anchor time
        db.catalogDao().upsert(CatalogCacheEntity(version = 99, json = PosJson.encodeToString(Catalog.serializer(), catalog), fetchedAtServer = 0))
    }

    fun close() {
        appScope.cancel()
        db.close()
    }

    companion object {
        val X = Selection("latte", "large", mapOf("oat" to 1, "extra_shot" to 1, "vanilla" to 1))
        val tc06 = listOf(CartLine(X, 2), CartLine(Selection("croissant"), 2), CartLine(Selection("brownie"), 2))
        val singleItem = listOf(CartLine(Selection("item"), 1))
    }
}
