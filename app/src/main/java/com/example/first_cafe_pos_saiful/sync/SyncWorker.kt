package com.example.first_cafe_pos_saiful.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** WorkManager entry point: network-constrained, exponential backoff (see [WorkManagerSyncScheduler]). */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val syncer: OrderSyncer,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (syncer.syncPending()) {
        SyncOutcome.DONE -> Result.success()
        SyncOutcome.RETRY -> Result.retry()
    }
}
