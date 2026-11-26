package com.example.first_cafe_pos_saiful

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.first_cafe_pos_saiful.sync.WorkManagerSyncScheduler
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncSchedulerTest {
    private lateinit var workManager: WorkManager

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        workManager = WorkManager.getInstance(context)
    }

    @Test fun `sync is unique work with a network constraint and waits while offline`() {
        WorkManagerSyncScheduler(workManager).enqueue()
        val infos = workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state) // constraint not met in the test env -> waits
    }

    @Test fun `enqueue while pending appends instead of dropping`() {
        val scheduler = WorkManagerSyncScheduler(workManager)
        scheduler.enqueue()
        scheduler.enqueue()
        val infos = workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NAME).get()
        assertEquals(2, infos.size)
    }
}
