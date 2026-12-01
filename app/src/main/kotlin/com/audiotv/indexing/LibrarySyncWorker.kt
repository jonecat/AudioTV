package com.audiotv.indexing

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.audiotv.AudioTvApplication

class LibrarySyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as AudioTvApplication
        val result = app.container.libraryIndexer.syncLibrary()
        return if (result.isSuccess) Result.success() else Result.failure()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "audiotv_smb_library_sync"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
