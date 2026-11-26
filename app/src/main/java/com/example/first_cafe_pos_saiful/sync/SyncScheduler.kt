package com.example.first_cafe_pos_saiful.sync

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.first_cafe_pos_saiful.AppConfig
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface SyncScheduler {
    fun enqueue()
}

@Singleton
class WorkManagerSyncScheduler @Inject constructor(private val workManager: WorkManager) : SyncScheduler {
    override fun enqueue() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, AppConfig.SYNC_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(UNIQUE_NAME)
            .build()
        // APPEND_OR_REPLACE: a sale saved while a sync is running still gets its own run afterwards.
        workManager.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    companion object {
        const val UNIQUE_NAME = "order-sync"
    }
}
