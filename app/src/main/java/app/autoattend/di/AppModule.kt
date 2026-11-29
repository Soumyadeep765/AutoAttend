package app.autoattend.di

import android.content.Context
import androidx.room.Room
import app.autoattend.data.db.AutoAttendDatabase
import app.autoattend.data.db.CallHistoryDao
import app.autoattend.data.db.HistoryRepositoryImpl
import app.autoattend.data.prefs.UserPreferencesDataSource
import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.gateway.CallPlacer
import app.autoattend.domain.gateway.DeviceLineStatus
import app.autoattend.domain.gateway.EmergencyDirectory
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.gateway.TokenFactory
import app.autoattend.domain.gateway.ZoneProvider
import app.autoattend.alarm.AlarmSchedulerImpl
import app.autoattend.permission.PermissionGatewayImpl
import app.autoattend.telecom.AndroidEmergencyDirectory
import app.autoattend.telecom.TelecomCallPlacer
import app.autoattend.telecom.TelecomLineStatus
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.ZoneId
import java.util.UUID
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SystemModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AutoAttendDatabase {
        return Room.databaseBuilder(context, AutoAttendDatabase::class.java, "autoattend.db").build()
    }

    @Provides
    fun provideHistoryDao(database: AutoAttendDatabase): CallHistoryDao = database.callHistoryDao()

    @Provides
    @Singleton
    fun provideClock(): AppClock = AppClock { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun provideZone(): ZoneProvider = ZoneProvider { ZoneId.systemDefault() }

    @Provides
    @Singleton
    fun provideTokens(): TokenFactory = TokenFactory { UUID.randomUUID().toString() }

    @Provides
    @Singleton
    fun provideLock(): AutomationLock = AutomationLock()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingModule {
    @Binds
    @Singleton
    abstract fun bindSchedule(impl: UserPreferencesDataSource): ScheduleRepository

    @Binds
    @Singleton
    abstract fun bindAttempts(impl: UserPreferencesDataSource): AttemptStore

    @Binds
    @Singleton
    abstract fun bindHistory(impl: HistoryRepositoryImpl): CallHistoryRepository

    @Binds
    @Singleton
    abstract fun bindAlarms(impl: AlarmSchedulerImpl): AlarmScheduler

    @Binds
    @Singleton
    abstract fun bindPermissions(impl: PermissionGatewayImpl): PermissionGateway

    @Binds
    @Singleton
    abstract fun bindEmergency(impl: AndroidEmergencyDirectory): EmergencyDirectory

    @Binds
    @Singleton
    abstract fun bindLine(impl: TelecomLineStatus): DeviceLineStatus

    @Binds
    @Singleton
    abstract fun bindPlacer(impl: TelecomCallPlacer): CallPlacer
}
