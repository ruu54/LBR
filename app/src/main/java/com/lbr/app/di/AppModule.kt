package com.lbr.app.di

import android.content.Context
import androidx.room.Room
import com.lbr.app.data.local.db.LbrDatabase
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.prefs.CompanionSettingsRepository
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.local.security.TinkSecureKeyStore
import com.lbr.app.domain.sync.MemorySyncAdapter
import com.lbr.app.domain.sync.NoOpLocalMemorySync
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideLbrDatabase(@ApplicationContext context: Context): LbrDatabase {
        return Room.databaseBuilder(
            context,
            LbrDatabase::class.java,
            "lbr.db"
        ).build()
    }

    @Provides
    fun providePlaceDao(db: LbrDatabase): PlaceDao = db.placeDao()

    @Provides
    fun provideTaskDao(db: LbrDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideVisitAndDeliveryDao(db: LbrDatabase): VisitAndDeliveryDao = db.visitAndDeliveryDao()

    @Provides
    fun provideMemoryAndSyncDao(db: LbrDatabase): MemoryAndSyncDao = db.memoryAndSyncDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): okhttp3.OkHttpClient = okhttp3.OkHttpClient()

    @Provides
    @Singleton
    fun provideGeminiClient(client: okhttp3.OkHttpClient): com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient =
        com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient(client)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds
    @Singleton
    abstract fun bindSecretStorage(impl: TinkSecureKeyStore): SecretStorage

    @Binds
    @Singleton
    abstract fun bindSettingsStore(impl: CompanionSettingsRepository): SettingsStore

    @Binds
    @Singleton
    abstract fun bindMemorySyncAdapter(impl: NoOpLocalMemorySync): MemorySyncAdapter
}
