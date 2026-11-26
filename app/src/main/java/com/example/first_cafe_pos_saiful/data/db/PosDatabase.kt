package com.example.first_cafe_pos_saiful.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        CatalogCacheEntity::class,
        CheckoutSessionEntity::class,
        CardAttemptEntity::class,
        OrderEntity::class,
        OrderLineEntity::class,
        PaymentEntity::class,
        ReceiptSequenceEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class PosDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun checkoutDao(): CheckoutDao
    abstract fun orderDao(): OrderDao

    companion object {
        const val NAME = "cafe_pos.db"
    }
}
