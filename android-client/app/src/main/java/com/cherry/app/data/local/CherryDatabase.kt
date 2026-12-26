package com.cherry.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TaskEntity::class,
        JpEntryEntity::class,
        ViolationEntity::class,
        RuleEntity::class,
        PeriodEntity::class,
        AppOpenEntity::class,
        ProfileEntity::class,
        RatingEventEntity::class,
        DailySnapshotEntity::class,
        OutboxOpEntity::class,
        ReminderEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class CherryDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun jpDao(): JpDao
    abstract fun violationDao(): ViolationDao
    abstract fun ruleDao(): RuleDao
    abstract fun periodDao(): PeriodDao
    abstract fun appOpenDao(): AppOpenDao
    abstract fun profileDao(): ProfileDao
    abstract fun ratingEventDao(): RatingEventDao
    abstract fun dailySnapshotDao(): DailySnapshotDao
    abstract fun outboxDao(): OutboxDao
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile
        private var INSTANCE: CherryDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN dailyStatusesJson TEXT NOT NULL DEFAULT '{}'")
            }
        }

        fun get(context: Context): CherryDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                CherryDatabase::class.java,
                "cherry_local.db",
            )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build()
                .also { INSTANCE = it }
        }
    }
}
