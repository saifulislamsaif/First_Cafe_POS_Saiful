package com.example.first_cafe_pos_saiful.data.repo

import com.example.cafepos.core.summary.SalesSummary
import com.example.cafepos.core.summary.TopItem
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.PaymentMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/** Part E: live summary for one business day, straight from Room Flows. */
@Singleton
class SummaryRepository @Inject constructor(private val orderDao: OrderDao) {
    fun observe(day: String): Flow<SalesSummary> = combine(
        orderDao.observeTotals(day),
        orderDao.observeMethodTotals(day),
        orderDao.observeTopItem(day),
    ) { totals, methods, top ->
        SalesSummary(
            totalPayable = totals.totalPayable,
            orderCount = totals.orderCount,
            topItem = top?.let { TopItem(it.productId, it.productName, it.units) },
            cashTotal = methods.firstOrNull { it.method == PaymentMethod.CASH }?.total ?: 0L,
            cardTotal = methods.firstOrNull { it.method == PaymentMethod.CARD }?.total ?: 0L,
            unsyncedCount = totals.unsyncedCount,
        )
    }
}
