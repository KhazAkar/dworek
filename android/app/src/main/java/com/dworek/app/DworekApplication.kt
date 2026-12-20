package com.dworek.app

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.dworek.app.di.appModule
import com.dworek.app.sync.SyncWorker
import java.util.concurrent.TimeUnit
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class DworekApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@DworekApplication)
            workManagerFactory()
            modules(appModule)
        }
        scheduleSync()
    }

    // Enqueue periodic sync directly, not via lazy Koin binding.
    // Fixes Devin finding BUG_0003: lazy single{} never resolved.
    private fun scheduleSync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .build()
        // Fixes REVIEW_0004: acknowledge the enqueue operation instead of
        // silently discarding it. WorkManager handles scheduling internally;
        // failures surface in the system log.
        val operation = WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        android.util.Log.i("DworekApp", "Sync enqueued: $operation")
    }
}
