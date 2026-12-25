package com.augi.schedule.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "semesters",
    indices = [Index(value = ["term_code"], unique = true)]
)
data class SemesterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "term_code") val termCode: String,
    @ColumnInfo(name = "cohort_year") val cohortYear: Int? = null,
    @ColumnInfo(name = "week1_monday_epoch_day") val week1MondayEpochDay: Long? = null,
    @ColumnInfo(name = "total_weeks") val totalWeeks: Int = 20,
    @ColumnInfo(name = "class_name") val className: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L
)

@Entity(
    tableName = "section_times",
    primaryKeys = ["semester_id", "section_no"]
)
data class SectionTimeEntity(
    @ColumnInfo(name = "semester_id") val semesterId: Long,
    @ColumnInfo(name = "section_no") val sectionNo: Int,
    @ColumnInfo(name = "start_minute") val startMinute: Int? = null,
    @ColumnInfo(name = "end_minute") val endMinute: Int? = null
)

@Entity(
    tableName = "plan_courses",
    indices = [Index(value = ["name"])]
)
data class PlanCourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "category_group") val categoryGroup: String,
    @ColumnInfo(name = "course_code") val courseCode: String,
    val name: String,
    val credit: Double?,
    @ColumnInfo(name = "lecture_hours") val lectureHours: Double? = null,
    @ColumnInfo(name = "practice_hours") val practiceHours: Double? = null,
    @ColumnInfo(name = "computer_hours") val computerHours: Double? = null,
    @ColumnInfo(name = "lab_hours") val labHours: Double? = null,
    @ColumnInfo(name = "other_hours") val otherHours: Double? = null,
    @ColumnInfo(name = "total_hours") val totalHours: Double? = null,
    @ColumnInfo(name = "open_terms_csv") val openTermsCsv: String = "",
    @ColumnInfo(name = "course_nature") val courseNature: String = "",
    @ColumnInfo(name = "course_attribute") val courseAttribute: String = "",
    @ColumnInfo(name = "completion_status") val completionStatus: String = "",
    @ColumnInfo(name = "source_row") val sourceRow: Int = 0
)

@Entity(
    tableName = "courses",
    indices = [Index(value = ["semester_id"])]
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "semester_id") val semesterId: Long,
    @ColumnInfo(name = "origin_key") val originKey: String? = null,
    val name: String,
    @ColumnInfo(name = "course_code") val courseCode: String? = null,
    val credit: Double? = null,
    @ColumnInfo(name = "credit_manually_edited") val creditManuallyEdited: Boolean = false,
    @ColumnInfo(name = "info_manually_edited") val infoManuallyEdited: Boolean = false,
    @ColumnInfo(name = "credit_source_label") val creditSourceLabel: String = "",
    @ColumnInfo(name = "default_teacher") val defaultTeacher: String? = null,
    @ColumnInfo(name = "unscheduled_weeks_csv") val unscheduledWeeksCsv: String = "",
    val note: String = "",
    @ColumnInfo(name = "color_index") val colorIndex: Int = 0,
    @ColumnInfo(name = "origin_type") val originType: String = "GRID"
)

@Entity(
    tableName = "course_slots",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["course_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["course_id"])]
)
data class CourseSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "course_id") val courseId: Long,
    @ColumnInfo(name = "day_of_week") val dayOfWeek: Int,
    @ColumnInfo(name = "start_section") val startSection: Int,
    @ColumnInfo(name = "end_section") val endSection: Int,
    @ColumnInfo(name = "weeks_csv") val weeksCsv: String,
    val room: String? = null,
    val teacher: String? = null,
    @ColumnInfo(name = "group_label") val groupLabel: String? = null,
    val source: String = "IMPORT",
    @ColumnInfo(name = "manually_edited") val manuallyEdited: Boolean = false,
    @ColumnInfo(name = "origin_signature") val originSignature: String = ""
)

@Entity(
    tableName = "todos",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["course_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["course_id"])]
)
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val note: String = "",
    @ColumnInfo(name = "due_date_epoch_day") val dueDateEpochDay: Long? = null,
    @ColumnInfo(name = "due_minute_of_day") val dueMinuteOfDay: Int? = null,
    val priority: Int = 1,
    @ColumnInfo(name = "course_id") val courseId: Long? = null,
    @ColumnInfo(name = "is_done") val isDone: Boolean = false,
    @ColumnInfo(name = "completed_at") val completedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    /** 提前多少分钟发系统通知；null 表示不提醒，0 表示到点提醒。需同时有截止日期与具体时间且未完成才生效。 */
    @ColumnInfo(name = "remind_before_minutes") val remindBeforeMinutes: Int? = null
)

@Entity(tableName = "schedule_events")
data class ScheduleEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val note: String = "",
    val location: String = "",
    @ColumnInfo(name = "start_epoch_day") val startEpochDay: Long,
    @ColumnInfo(name = "start_minute") val startMinute: Int,
    @ColumnInfo(name = "end_epoch_day") val endEpochDay: Long,
    @ColumnInfo(name = "end_minute") val endMinute: Int,
    @ColumnInfo(name = "color_index") val colorIndex: Int = 3,
    /** 提前多少分钟发系统通知；null 表示不提醒，0 表示到点提醒。 */
    @ColumnInfo(name = "remind_before_minutes") val remindBeforeMinutes: Int? = null
)

@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(
    tableName = "gpa_entries",
    indices = [Index(value = ["ref_key"])]
)
data class GpaEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "ref_key") val refKey: String,
    val name: String,
    @ColumnInfo(name = "course_code") val courseCode: String = "",
    @ColumnInfo(name = "credit_text") val creditText: String = "",
    @ColumnInfo(name = "grade_point_text") val gradePointText: String = "",
    val source: String = "",
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0
)
