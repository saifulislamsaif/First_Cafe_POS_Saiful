package com.example.first_cafe_pos_saiful

import android.app.Application
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.Seeder
import com.example.first_cafe_pos_saiful.di.ApplicationScope
import com.example.first_cafe_pos_saiful.payment.PaymentCoordinator
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import com.example.first_cafe_pos_saiful.terminal.RemoteCardTerminal
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class PosApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var coordinator: PaymentCoordinator
    @Inject lateinit var seeder: Seeder
    @Inject lateinit var catalogs: CatalogRepository
    @Inject lateinit var scheduler: SyncScheduler
    @Inject @ApplicationScope lateinit var scope: CoroutineScope
    @Inject lateinit var terminal: RemoteCardTerminal

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        if (!isMainProcess()) return // the :terminal process only hosts TerminalService
        terminal.bind()
        scope.launch {
            coordinator.recover()          // resolve card attempts interrupted by process death (queryStatus only)
            seeder.seedIfNeeded()          // Appendix B, once
            scheduler.enqueue()            // anything left unsynced (C3)
            catalogs.refreshUntilSuccess() // also re-anchors server time
        }
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trim { it <= ' ' || it == '\u0000' } }.getOrNull()
        return name == null || name == packageName
    }
}
