package com.augi.schedule

import android.app.Application
import androidx.room.Room
import com.augi.schedule.data.db.AppDatabase
import com.augi.schedule.data.repo.ScheduleRepository
import com.augi.schedule.data.repo.SettingsStore
import com.augi.schedule.notify.NotificationHelper

class KebiaoApp : Application() {
    val database: AppDatabase by lazy {
        Room.databaseBuilder(applicationContext, AppDatabase::class.java, "kebiao.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()
    }
    val repository: ScheduleRepository by lazy { ScheduleRepository(database) }
    val settingsStore: SettingsStore by lazy { SettingsStore(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
    }
}
