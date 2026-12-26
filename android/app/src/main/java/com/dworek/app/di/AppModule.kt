package com.dworek.app.di

import android.content.Context
import androidx.room.Room
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.dworek.app.data.api.SyncApi
import com.dworek.app.data.db.DworekDatabase
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.FoodCacheRepository
import com.dworek.app.data.repository.TargetRepository
import com.dworek.app.sync.SyncWorker
import com.dworek.app.ui.screens.AddFoodViewModel
import com.dworek.app.ui.screens.SetupViewModel
import com.dworek.app.ui.screens.TodayViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

// Koin modules per ADR-2026-12-20-003.
// Four groups: database, network, auth, sync.

private const val PREFS_NAME = "dworek_secure_prefs"
private const val KEY_AUTH_TOKEN = "auth_token"
private const val KEY_USER_ID = "user_id"
private const val KEY_HOUSEHOLD_ID = "household_id"

class AuthStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var authToken: String?
        get() = prefs.getString(KEY_AUTH_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_AUTH_TOKEN, value).apply()

    var userId: String?
        get() = prefs.getString(KEY_USER_ID, null)
        set(value) = prefs.edit().putString(KEY_USER_ID, value).apply()

    var householdId: String?
        get() = prefs.getString(KEY_HOUSEHOLD_ID, null)
        set(value) = prefs.edit().putString(KEY_HOUSEHOLD_ID, value).apply()

    val isAuthenticated: Boolean
        get() = authToken != null

    fun clear() {
        prefs.edit().clear().apply()
    }
}

val appModule = module {
    // Auth
    single { AuthStore(androidContext()) }

    // Database
    single {
        Room.databaseBuilder(
            androidContext(),
            DworekDatabase::class.java,
            "dworek.db"
        )
            .addMigrations(com.dworek.app.data.db.MIGRATION_1_2)
            .build()
    }
    single { get<DworekDatabase>().diaryDao() }
    single { get<DworekDatabase>().targetDao() }
    single { get<DworekDatabase>().workoutDao() }
    single { get<DworekDatabase>().settingDao() }
    single { get<DworekDatabase>().syncStateDao() }
    single { get<DworekDatabase>().profileDao() }
    single { get<DworekDatabase>().householdCacheDao() }
    single { get<DworekDatabase>().foodCacheDao() }

    // Repositories (ADR-2026-12-20-006)
    single { DiaryRepository(get(), get()) }
    single { FoodCacheRepository(get()) }
    single { TargetRepository(get()) }

    // Network
    single<com.dworek.app.data.api.SyncClient> {
        val authStore = get<AuthStore>()
        SyncApi(
            baseUrl = com.dworek.app.BuildConfig.SYNC_BASE_URL,
            tokenProvider = { authStore.authToken }
        )
    }

    // Sync: worker binding only. Periodic enqueue lives in
    // DworekApplication.scheduleSync() (fixes Devin BUG_0003).
    workerOf(::SyncWorker)

    // ViewModels
    viewModelOf(::SetupViewModel)
    viewModelOf(::TodayViewModel)
    viewModelOf(::AddFoodViewModel)
}
