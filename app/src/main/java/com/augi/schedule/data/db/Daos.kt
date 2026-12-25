package com.augi.schedule.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SemesterDao {
    @Query("SELECT * FROM semesters ORDER BY id ASC")
    fun observeAll(): Flow<List<SemesterEntity>>

    @Query("SELECT * FROM semesters ORDER BY id ASC")
    suspend fun getAll(): List<SemesterEntity>

    @Query("SELECT * FROM semesters WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SemesterEntity?

    @Query("SELECT * FROM semesters WHERE term_code = :termCode LIMIT 1")
    suspend fun findByTermCode(termCode: String): SemesterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SemesterEntity): Long

    @Update
    suspend fun update(entity: SemesterEntity)

    @Delete
    suspend fun delete(entity: SemesterEntity)

    @Query("SELECT * FROM section_times WHERE semester_id = :semesterId ORDER BY section_no")
    fun observeSectionTimes(semesterId: Long): Flow<List<SectionTimeEntity>>

    @Query("SELECT * FROM section_times WHERE semester_id = :semesterId ORDER BY section_no")
    suspend fun getSectionTimesForSemester(semesterId: Long): List<SectionTimeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSectionTime(entity: SectionTimeEntity)

    @Query("DELETE FROM section_times WHERE semester_id = :semesterId")
    suspend fun deleteSectionTimesForSemester(semesterId: Long)
}

@Dao
interface PlanCourseDao {
    @Query("SELECT * FROM plan_courses ORDER BY CASE WHEN source_row < 0 THEN 1 ELSE 0 END ASC, source_row ASC, id ASC")
    fun observeAll(): Flow<List<PlanCourseEntity>>

    @Query("SELECT * FROM plan_courses ORDER BY CASE WHEN source_row < 0 THEN 1 ELSE 0 END ASC, source_row ASC, id ASC")
    suspend fun getAll(): List<PlanCourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<PlanCourseEntity>)

    @Query("DELETE FROM plan_courses")
    suspend fun deleteAll()

    @Query("SELECT value FROM meta WHERE key = :key LIMIT 1")
    suspend fun getMeta(key: String): String?

    @Query("SELECT value FROM meta WHERE key = :key LIMIT 1")
    fun observeMeta(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setMeta(meta: MetaEntity)
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses WHERE semester_id = :semesterId ORDER BY id ASC")
    fun observeForSemester(semesterId: Long): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE semester_id = :semesterId ORDER BY id ASC")
    suspend fun getForSemester(semesterId: Long): List<CourseEntity>

    @Query("SELECT * FROM courses ORDER BY id ASC")
    suspend fun getAllCourses(): List<CourseEntity>

    @Query("SELECT * FROM courses ORDER BY id ASC")
    fun observeAllCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CourseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CourseEntity): Long

    @Update
    suspend fun update(entity: CourseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun updateAll(items: List<CourseEntity>)

    @Delete
    suspend fun delete(entity: CourseEntity)

    @Query("DELETE FROM courses WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM courses WHERE semester_id = :semesterId")
    suspend fun deleteAllForSemester(semesterId: Long)

    @Query("SELECT * FROM course_slots ORDER BY id ASC")
    fun observeAllSlots(): Flow<List<CourseSlotEntity>>

    @Query("SELECT cs.* FROM course_slots cs INNER JOIN courses c ON cs.course_id = c.id WHERE c.semester_id = :semesterId ORDER BY cs.day_of_week, cs.start_section")
    fun observeSlotsForSemester(semesterId: Long): Flow<List<CourseSlotEntity>>

    @Query("SELECT cs.* FROM course_slots cs INNER JOIN courses c ON cs.course_id = c.id WHERE c.semester_id = :semesterId")
    suspend fun getSlotsForSemester(semesterId: Long): List<CourseSlotEntity>

    @Query("SELECT * FROM course_slots WHERE course_id = :courseId ORDER BY start_section ASC")
    suspend fun getSlotsForCourse(courseId: Long): List<CourseSlotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSlot(entity: CourseSlotEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSlots(items: List<CourseSlotEntity>)

    @Update
    suspend fun updateSlot(entity: CourseSlotEntity)

    @Delete
    suspend fun deleteSlot(entity: CourseSlotEntity)

    @Query("DELETE FROM course_slots WHERE id IN (:ids)")
    suspend fun deleteSlotsByIds(ids: List<Long>)

    @Query("DELETE FROM course_slots WHERE id = :id")
    suspend fun deleteSlotById(id: Long)
}

@Dao
interface TodoDao {
    @Query("SELECT * FROM todos ORDER BY is_done ASC, COALESCE(due_date_epoch_day, 999999999) ASC, COALESCE(due_minute_of_day, 99999) ASC, priority DESC, id DESC")
    fun observeAll(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos")
    suspend fun getAllList(): List<TodoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TodoEntity): Long

    @Update
    suspend fun update(entity: TodoEntity)

    @Delete
    suspend fun delete(entity: TodoEntity)
}

@Dao
interface ScheduleEventDao {
    @Query("SELECT * FROM schedule_events ORDER BY start_epoch_day ASC, start_minute ASC")
    fun observeAll(): Flow<List<ScheduleEventEntity>>

    @Query("SELECT * FROM schedule_events")
    suspend fun getAllList(): List<ScheduleEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ScheduleEventEntity): Long

    @Delete
    suspend fun delete(entity: ScheduleEventEntity)
}

@Dao
interface GpaDao {
    @Query("SELECT * FROM gpa_entries ORDER BY sort_order ASC, id ASC")
    fun observeAll(): Flow<List<GpaEntryEntity>>

    @Query("SELECT * FROM gpa_entries ORDER BY sort_order ASC, id ASC")
    suspend fun getAll(): List<GpaEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: GpaEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<GpaEntryEntity>)

    @Delete
    suspend fun delete(entity: GpaEntryEntity)

    @Query("DELETE FROM gpa_entries")
    suspend fun deleteAll()

    @Query("SELECT COALESCE(MAX(sort_order), 0) FROM gpa_entries")
    suspend fun maxSortOrder(): Int

    @Query("SELECT * FROM gpa_entries WHERE ref_key = :refKey LIMIT 1")
    suspend fun findByRefKey(refKey: String): GpaEntryEntity?

    @Query("UPDATE gpa_entries SET credit_text = :text WHERE id = :id")
    suspend fun updateCreditText(id: Long, text: String)

    @Query("UPDATE gpa_entries SET grade_point_text = :text WHERE id = :id")
    suspend fun updateGradePointText(id: Long, text: String)
}
