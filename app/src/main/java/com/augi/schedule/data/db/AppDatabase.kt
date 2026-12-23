package com.augi.schedule.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        SemesterEntity::class,
        SectionTimeEntity::class,
        PlanCourseEntity::class,
        CourseEntity::class,
        CourseSlotEntity::class,
        TodoEntity::class,
        ScheduleEventEntity::class,
        MetaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun semesterDao(): SemesterDao
    abstract fun planCourseDao(): PlanCourseDao
    abstract fun courseDao(): CourseDao
    abstract fun todoDao(): TodoDao
    abstract fun scheduleEventDao(): ScheduleEventDao
}
