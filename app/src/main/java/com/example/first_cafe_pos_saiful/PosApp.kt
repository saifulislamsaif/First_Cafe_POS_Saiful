package com.example.first_cafe_pos_saiful

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.Seeder
import com.example.first_cafe_pos_saiful.di.ApplicationScope
import com.example.first_cafe_pos_saiful.payment.PaymentCoordinator
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PosApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var coordinator: PaymentCoordinator
    @Inject lateinit var seeder: Seeder
    @Inject lateinit var catalogs: CatalogRepository
    @Inject lateinit var scheduler: SyncScheduler
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            coordinator.recover()          // resolve card attempts interrupted by process death (queryStatus only)
            seeder.seedIfNeeded()          // Appendix B, once
            scheduler.enqueue()            // anything left unsynced (C3)
            catalogs.refreshUntilSuccess() // also re-anchors server time
        }
    }
}
