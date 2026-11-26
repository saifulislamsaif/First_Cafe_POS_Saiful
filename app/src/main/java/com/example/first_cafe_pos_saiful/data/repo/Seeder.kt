package com.example.first_cafe_pos_saiful.data.repo

import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.seed.SeedPayment
import com.example.cafepos.core.summary.priceSeeds
import com.example.cafepos.core.time.TimeSource
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.PaymentMethod
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads the Appendix B orders once. They are priced by the real engine with the v1 catalog (the prices in force on
 * 20 Nov) and stored through the same write path as live sales. They are historical, so they are stored as SYNCED.
 */
@Singleton
class Seeder @Inject constructor(
    private val checkout: CheckoutRepository,
    private val orderDao: OrderDao,
) {
    suspend fun seedIfNeeded() {
        val priced = priceSeeds(FakeCatalogData.v1).sortedBy { it.serverTime }
        for (p in priced) {
            val clientId = "seed-${p.seed.label}"
            if (orderDao.orderByClientId(clientId) != null) continue
            val payable = p.breakdown.payable
            val payments = when (val pay = p.seed.payment) {
                SeedPayment.Cash -> listOf(NewPayment(PaymentMethod.CASH, payable, tendered = payable, change = 0))
                SeedPayment.Card -> listOf(NewPayment(PaymentMethod.CARD, payable, cardRef = "$clientId-C1", authCode = "SEED"))
                is SeedPayment.Split -> listOf(
                    NewPayment(PaymentMethod.CARD, pay.cardAmount, cardRef = "$clientId-C1", authCode = "SEED"),
                    NewPayment(PaymentMethod.CASH, payable - pay.cardAmount, tendered = payable - pay.cardAmount, change = 0),
                )
            }
            checkout.writePaidOrder(
                PaidOrder(
                    clientId = clientId,
                    breakdown = p.breakdown,
                    businessDay = p.seed.serverTime(com.example.cafepos.core.seed.SeedOrders.DAY, FakeCatalogData.v1.timeZone)
                        .let { com.example.cafepos.core.time.BusinessDay.key(it, FakeCatalogData.v1.timeZone) },
                    createdAtServer = p.serverTime,
                    completedAtServer = p.serverTime,
                    timeSource = TimeSource.SERVER,
                    payments = payments,
                    syncStatus = SyncStatus.SYNCED,
                    serverOrderNo = "SEED-${p.seed.label}",
                ),
            )
        }
    }
}
