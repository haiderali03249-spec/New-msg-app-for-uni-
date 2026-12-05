package com.example.mesh

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.CampusMeshApp
import java.util.concurrent.TimeUnit

class MeshCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CampusMeshApp ?: return Result.success()
        app.container.meshRouter.cleanupExpiredData()
        app.container.meshRouter.processPendingRelayQueue()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "campus_mesh_periodic_maintenance"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MeshCleanupWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
