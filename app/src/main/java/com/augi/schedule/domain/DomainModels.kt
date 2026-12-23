package com.augi.schedule.domain

data class ParsedSlot(
    val dayOfWeek: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: Set<Int>,
    val room: String? = null,
    val teacher: String? = null,
    val groupLabel: String? = null
) {
    val signature: String
        get() = "$dayOfWeek|$startSection|$endSection|${WeekCodec.encode(weeks)}"

    val identityKey: String
        get() = listOf(dayOfWeek, startSection, endSection, WeekCodec.encode(weeks), room.orEmpty(), teacher.orEmpty(), groupLabel.orEmpty()).joinToString("|")

    val sectionCount: Int get() = (endSection - startSection + 1).coerceAtLeast(0)
}

enum class CourseOrigin { GRID, FOOTER_NOTE, MANUAL }

data class ParsedCourse(
    val name: String,
    val originKey: String,
    val slots: List<ParsedSlot> = emptyList(),
    val unscheduledWeeks: Set<Int> = emptySet(),
    val defaultTeacher: String? = null,
    val groupLabels: List<String> = emptyList(),
    val courseCode: String? = null,
    val origin: CourseOrigin = CourseOrigin.GRID,
    val note: String = "",
    val csvCredit: Double? = null
) {
    val inferredHours: Int
        get() = slots.sumOf { it.weeks.size * it.sectionCount }

    val occurrenceCount: Int get() = slots.sumOf { it.weeks.size }
}

data class ScheduleParseResult(
    val termCode: String?,
    val className: String?,
    val major: String?,
    val courses: List<ParsedCourse>,
    val warnings: List<String>,
    val isFlatCsv: Boolean = false,
    val infoMessages: List<String> = emptyList()
)

data class PlanCourseDraft(
    val localId: Long = 0L,
    val categoryGroup: String,
    val courseCode: String,
    val name: String,
    val credit: Double?,
    val lectureHours: Double?,
    val practiceHours: Double?,
    val computerHours: Double?,
    val labHours: Double?,
    val otherHours: Double?,
    val totalHours: Double?,
    val openTerms: Set<Int>,
    val courseNature: String,
    val courseAttribute: String,
    val completionStatus: String,
    val sourceRow: Int
) {
    val isCompleted: Boolean get() = completionStatus.startsWith("已修")
    val stableKey: String get() = if (localId != 0L) "db_$localId" else "row_$sourceRow"
}

data class PlanParseResult(
    val title: String,
    val cohortYear: Int?,
    val courses: List<PlanCourseDraft>,
    val skippedSummaryRows: Int,
    val warnings: List<String>
)

enum class CreditMatchStatus {
    AUTO_UNIQUE,
    AUTO_SAME_CREDIT,
    AUTO_SCORED,
    COMPLETED_FALLBACK,
    AMBIGUOUS,
    NOT_IN_PLAN,
    ALL_COMPLETED_EXCLUDED
}

data class CreditCandidate(
    val planCourse: PlanCourseDraft,
    val score: Int,
    val creditValue: Double,
    val exactHoursMatch: Boolean
)

data class CreditMatchResult(
    val status: CreditMatchStatus,
    val credit: Double?,
    val representative: PlanCourseDraft?,
    val candidateCredits: List<Double>,
    val candidates: List<CreditCandidate>,
    val reason: String
) {
    val needsUserConfirm: Boolean
        get() = status == CreditMatchStatus.AMBIGUOUS ||
            status == CreditMatchStatus.NOT_IN_PLAN ||
            status == CreditMatchStatus.ALL_COMPLETED_EXCLUDED
}
