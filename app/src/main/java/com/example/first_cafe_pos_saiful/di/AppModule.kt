package com.example.first_cafe_pos_saiful.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.example.cafepos.core.api.FakeOrderSocket
import com.example.cafepos.core.api.FakePosApi
import com.example.cafepos.core.api.FakeServerClock
import com.example.cafepos.core.api.FakeServerControls
import com.example.cafepos.core.api.FileFakeServerStore
import com.example.cafepos.core.api.NetworkStatus
import com.example.cafepos.core.api.PosApi
import com.example.cafepos.core.payment.CardPaymentGateway
import com.example.cafepos.core.payment.CardTerminal
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.db.CatalogDao
import com.example.first_cafe_pos_saiful.data.db.CheckoutDao
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.PosDatabase
import com.example.first_cafe_pos_saiful.data.time.AndroidDeviceClock
import com.example.first_cafe_pos_saiful.data.time.AndroidNetworkStatus
import com.example.first_cafe_pos_saiful.data.time.PrefsTimeAnchorStore
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import com.example.first_cafe_pos_saiful.terminal.RemoteCardTerminal
import com.example.first_cafe_pos_saiful.sync.WorkManagerSyncScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): PosDatabase =
        Room.databaseBuilder(context, PosDatabase::class.java, PosDatabase.NAME).build()

    @Provides fun catalogDao(db: PosDatabase): CatalogDao = db.catalogDao()
    @Provides fun checkoutDao(db: PosDatabase): CheckoutDao = db.checkoutDao()
    @Provides fun orderDao(db: PosDatabase): OrderDao = db.orderDao()

    @Provides @Singleton
    fun deviceClock(@ApplicationContext context: Context): DeviceClock = AndroidDeviceClock(context)

    @Provides @Singleton
    fun serverTimeKeeper(@ApplicationContext context: Context, device: DeviceClock): ServerTimeKeeper =
        ServerTimeKeeper(device, PrefsTimeAnchorStore(context, "server_time_anchor"))

    @Provides @Singleton
    fun networkStatus(@ApplicationContext context: Context): NetworkStatus = AndroidNetworkStatus(context)

    /** The fake backend. Its state and clock live in their own files, as if on another machine. */
    @Provides @Singleton
    fun fakePosApi(@ApplicationContext context: Context, device: DeviceClock, network: NetworkStatus): FakePosApi =
        FakePosApi(
            store = FileFakeServerStore(File(context.filesDir, "fake_server/state.json")),
            clock = FakeServerClock(device, PrefsTimeAnchorStore(context, "fake_server_clock")),
            network = network,
        )

    @Provides fun posApi(fake: FakePosApi): PosApi = fake
    @Provides fun fakeServerControls(fake: FakePosApi): FakeServerControls = fake

    @Provides @Singleton
    fun fakeOrderSocket(controls: FakeServerControls): FakeOrderSocket = FakeOrderSocket(controls)

    @Provides @Singleton
    fun remoteCardTerminal(@ApplicationContext context: Context): RemoteCardTerminal = RemoteCardTerminal(context)

    @Provides @Singleton
    fun cardGateway(terminal: RemoteCardTerminal): CardPaymentGateway = CardPaymentGateway(terminal as CardTerminal)

    @Provides @Singleton @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds abstract fun syncScheduler(impl: WorkManagerSyncScheduler): SyncScheduler
}
