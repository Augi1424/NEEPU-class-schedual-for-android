package com.augi.schedule.domain

/**
 * 标准明细 CSV 导出，保证导出的文件可以直接再导入回来（含未固定时段的集中实践课与学分）。
 */
data class ExportCourseRow(
    val id: Long,
    val name: String,
    val code: String?,
    val credit: Double?,
    val defaultTeacher: String?
)

data class ExportSlotRow(
    val courseId: Long,
    val dayOfWeek: Int,
    val startSection: Int,
    val endSection: Int,
    val weeksCsv: String,
    val room: String?,
    val teacher: String?,
    val groupLabel: String?
)

object CourseCsvExporter {
    val HEADER = listOf("学年学期", "课程名称", "课程编号", "星期", "开始节次", "结束节次", "周次", "教室", "教师", "教学班", "学分", "课程类型")

    fun buildCsv(
        termCode: String,
        courses: List<ExportCourseRow>,
        slots: List<ExportSlotRow>,
        unscheduledWeeksByCourse: Map<Long, Set<Int>>
    ): String {
        val lines = mutableListOf(CsvCodec.formatRow(HEADER))
        val courseById = courses.associateBy { it.id }
        val slotCourseIds = slots.map { it.courseId }.toSet()

        for (c in courses) {
            val creditText = CreditFormat.format(c.credit)
            val courseSlots = slots.filter { it.courseId == c.id }
            for (s in courseSlots) {
                val weeksReadable = WeekCodec.formatRanges(WeekCodec.decode(s.weeksCsv), ",").ifEmpty { s.weeksCsv }
                lines.add(
                    CsvCodec.formatRow(
                        listOf(
                            termCode, c.name, c.code.orEmpty(), ScheduleLogic.dayLabel(s.dayOfWeek),
                            s.startSection.toString(), s.endSection.toString(), weeksReadable,
                            s.room.orEmpty(), s.teacher.orEmpty(), s.groupLabel.orEmpty(), creditText, "固定课表"
                        )
                    )
                )
            }
            val unsched = unscheduledWeeksByCourse[c.id].orEmpty()
            if (unsched.isNotEmpty()) {
                lines.add(
                    CsvCodec.formatRow(
                        listOf(
                            termCode, c.name, c.code.orEmpty(), "未固定",
                            "", "", WeekCodec.formatRanges(unsched, ","),
                            "", c.defaultTeacher.orEmpty(), "", creditText, "集中实践"
                        )
                    )
                )
            }
        }
        // 若课程没有任何 slot 也没有 unscheduledWeeks，用空周次+“未固定”导出，重导入时不会编造周次
        for (c in courses) {
            if (c.id !in slotCourseIds && unscheduledWeeksByCourse[c.id].isNullOrEmpty()) {
                lines.add(
                    CsvCodec.formatRow(
                        listOf(termCode, c.name, c.code.orEmpty(), "未固定", "", "", "", "", c.defaultTeacher.orEmpty(), "", CreditFormat.format(c.credit), "手动课程")
                    )
                )
            }
        }
        return "\uFEFF" + lines.joinToString("\r\n") + "\r\n"
    }
}
