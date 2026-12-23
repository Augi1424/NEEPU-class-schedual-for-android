package com.augi.schedule.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SemesterEntity::class,
        SectionTimeEntity::class,
        PlanCourseEntity::class,
        CourseEntity::class,
        CourseSlotEntity::class,
        TodoEntity::class,
        ScheduleEventEntity::class,
        MetaEntity::class,
        GpaEntryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun semesterDao(): SemesterDao
    abstract fun planCourseDao(): PlanCourseDao
    abstract fun courseDao(): CourseDao
    abstract fun todoDao(): TodoDao
    abstract fun scheduleEventDao(): ScheduleEventDao
    abstract fun gpaDao(): GpaDao

    companion object {
        /** v1 -> v2：仅新增 GPA 计算条目表，不动原有 8 张表，覆盖安装后历史课表/待办/日程完整保留。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `gpa_entries` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ref_key` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`course_code` TEXT NOT NULL, " +
                        "`credit_text` TEXT NOT NULL, " +
                        "`grade_point_text` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`sort_order` INTEGER NOT NULL" +
                        ")"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gpa_entries_ref_key` ON `gpa_entries` (`ref_key`)")
            }
        }
    }
}
