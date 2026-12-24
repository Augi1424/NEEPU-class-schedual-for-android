package com.augi.schedule.domain

import java.util.Locale

object ScheduleParser {
    private val WEEKS = """(\d+(?:\s*[-–—~]\s*\d+)?(?:\s*[,，、]\s*\d+(?:\s*[-–—~]\s*\d+)?)*)"""
    private val TIME_RANGE_RE = Regex("""$WEEKS\s*\(\s*\[?\s*(周|单|单周|双|双周)\s*\]?\s*\)\s*\[\s*(\d+)\s*[-–—~]\s*(\d+)\s*节\s*\]""")
    private val TIME_SINGLE_RE = Regex("""$WEEKS\s*\(\s*\[?\s*(周|单|单周|双|双周)\s*\]?\s*\)\s*\[\s*(\d+)\s*节\s*\]""")
    private val TIME_BARE_RE = Regex("""$WEEKS\s*周\s*[\[（(]\s*(\d+)\s*[-–—~]\s*(\d+)\s*节\s*[\]）)]""")
    private val BIG_PERIOD_RE = Regex("""第\s*([一二三四五六七八九十0-9]+)\s*大?节""")
    private val FOOTER_ITEM_RE = Regex("""^(.+)\s+(\S+)\s+第?\s*((?:\d|\s|[,，、\-–—~])+)\s*周$""")
    private val TERM_CODE_RE = Regex("""(\d{4}\s*-\s*\d{4}\s*-\s*\d+)""")

    private data class TimeParts(val weeks: Set<Int>, val start: Int, val end: Int)

    private class CourseAccumulator(val displayName: String, val key: String, val origin: CourseOrigin) {
        val slots = LinkedHashMap<String, ParsedSlot>()
        val groupLabels = LinkedHashSet<String>()
        val teachers = LinkedHashSet<String>()
        var courseCode: String? = null
        var csvCredit: Double? = null
        val unscheduledWeeks = sortedSetOf<Int>()
        val noteParts = LinkedHashSet<String>()

        fun build(): ParsedCourse = ParsedCourse(
            name = displayName,
            originKey = key,
            slots = slots.values.toList(),
            unscheduledWeeks = unscheduledWeeks.toSet(),
            defaultTeacher = teachers.firstOrNull(),
            groupLabels = groupLabels.toList(),
            courseCode = courseCode,
            origin = origin,
            note = noteParts.joinToString("；"),
            csvCredit = csvCredit
        )
    }

    fun parse(grid: TableGrid, fileName: String = ""): ScheduleParseResult {
        val flatHeader = findFlatHeader(grid)
        return if (flatHeader != null) parseFlatCsv(grid, flatHeader, fileName)
        else parseGrid(grid, fileName)
    }

    private data class FlatHeader(val rowIndex: Int, val cols: Map<String, Int>)

    private val aliases = mapOf(
        "term" to listOf("学年学期", "学期", "开课学期"),
        "name" to listOf("课程名称", "课程名", "课程"),
        "code" to listOf("课程编号", "课程代码", "课程号"),
        "day" to listOf("星期", "周几", "星期几", "上课星期"),
        "start" to listOf("开始节次", "起始节次", "开始节", "起始节", "起始小节"),
        "end" to listOf("结束节次", "结束节", "终止节次", "终止节"),
        "sectionRange" to listOf("节次", "小节", "上课节次"),
        "weeks" to listOf("周次", "周范围", "上课周", "开设周次"),
        "room" to listOf("教室", "上课地点", "地点"),
        "teacher" to listOf("教师", "任课教师", "老师"),
        "group" to listOf("教学班", "教学班名称", "上课班组"),
        "credit" to listOf("学分")
    )

    private fun findFlatHeader(grid: TableGrid): FlatHeader? {
        for (r in 0 until minOf(grid.rowCount, 30)) {
            val map = HashMap<String, Int>()
            for (c in 0 until grid.columnCount) {
                val h = TextNorm.header(grid.rawAt(r, c))
                if (h.isEmpty()) continue
                for ((key, names) in aliases) {
                    if (key !in map && h in names) map[key] = c
                }
            }
            val hasSections = (map.containsKey("start") && map.containsKey("end")) || map.containsKey("sectionRange")
            if (map.containsKey("name") && map.containsKey("weeks") && map.containsKey("day") && hasSections) {
                return FlatHeader(r, map)
            }
        }
        return null
    }

    private fun parseFlatCsv(grid: TableGrid, header: FlatHeader, fileName: String): ScheduleParseResult {
        val warnings = mutableListOf<String>()
        val builders = LinkedHashMap<String, CourseAccumulator>()
        var termCode: String? = null

        header.cols["term"]?.let { tc ->
            for (r in (header.rowIndex + 1) until grid.rowCount) {
                val t = extractTermCode(grid.rawAt(r, tc))
                if (t != null) { termCode = t; break }
            }
        }

        for (r in (header.rowIndex + 1) until grid.rowCount) {
            fun cell(key: String): String = header.cols[key]?.let { grid.rawAt(r, it).trim() } ?: ""
            val name = cell("name").replace('\n', ' ').trim()
            if (name.isEmpty()) continue
            val weekText = cell("weeks")
            val dayText = cell("day")
            val key = TextNorm.name(name)
            if (weekText.isEmpty()) {
                if (dayText.isEmpty() || dayText.contains("未固定") || dayText.contains("待定")) {
                    val acc = builders.getOrPut(key) { CourseAccumulator(name, key, CourseOrigin.MANUAL) }
                    val c0 = cell("credit").let { parseCredit(it) }
                    if (c0 != null && acc.csvCredit == null) acc.csvCredit = c0
                    cell("code").takeIf { it.isNotEmpty() }?.let { if (acc.courseCode == null) acc.courseCode = it }
                } else {
                    warnings.add("第 ${r + 1} 行「$name」未填写周次，已跳过该行")
                }
                continue
            }

            val weeks = try {
                WeekCodec.parse(weekText)
            } catch (e: Exception) {
                warnings.add("第 ${r + 1} 行「$name」周次无法识别（$weekText），已跳过该行：${e.message}")
                continue
            }

            val acc = builders.getOrPut(key) { CourseAccumulator(name, key, CourseOrigin.MANUAL) }
            cell("code").takeIf { it.isNotEmpty() }?.let { if (acc.courseCode == null) acc.courseCode = it }
            val creditText = cell("credit")
            if (creditText.isNotEmpty()) {
                val c = parseCredit(creditText)
                if (c == null) {
                    warnings.add("第 ${r + 1} 行「$name」学分“$creditText”不是数字，已在预览中留空")
                } else if (acc.csvCredit == null) {
                    acc.csvCredit = c
                } else if (kotlin.math.abs(acc.csvCredit!! - c) > 1e-6) {
                    warnings.add("课程「$name」在明细 CSV 中出现了不同学分（${CreditFormat.format(acc.csvCredit)} 与 ${CreditFormat.format(c)}），已暂用前者，请在预览核对")
                }
            }
            cell("group").takeIf { it.isNotEmpty() }?.let { acc.groupLabels.add(it) }
            cell("teacher").takeIf { it.isNotEmpty() }?.let { acc.teachers.add(it) }

            val day = parseDayValue(dayText)
            if (day == null) {
                if (dayText.isEmpty() || dayText.contains("未固定") || dayText.contains("待定") || dayText == "无") {
                    acc.unscheduledWeeks.addAll(weeks)
                } else {
                    warnings.add("第 ${r + 1} 行「$name」星期“$dayText”无法识别，已跳过该行")
                }
                continue
            }

            val sections: Pair<Int, Int>? = if (cell("start").isNotEmpty() || cell("end").isNotEmpty()) {
                val s = cell("start").toIntOrNull()
                val e = cell("end").toIntOrNull() ?: s
                if (s != null && e != null) Pair(s, e) else null
            } else {
                val sr = cell("sectionRange")
                val m = Regex("""(\d+)\s*[-–—~]\s*(\d+)""").find(sr)
                if (m != null) Pair(m.groupValues[1].toInt(), m.groupValues[2].toInt())
                else sr.toIntOrNull()?.let { Pair(it, it) }
            }

            if (sections == null || sections.first < 1 || sections.second < sections.first || sections.second > 30) {
                warnings.add("第 ${r + 1} 行「$name」节次“${cell("start")}-${cell("end")}”无效，已跳过该行")
                continue
            }
            val room = normalizeRoom(cell("room"))
            val teacher = cell("teacher").ifEmpty { null }
            val group = cell("group").ifEmpty { null }
            val slot = ParsedSlot(day, sections.first, sections.second, weeks, room, teacher, group)
            acc.slots.putIfAbsent(slot.identityKey, slot)
        }

        val courses = builders.values.map { it.build() }
        if (courses.isEmpty()) throw TableFormatException("明细 CSV 表头已识别，但没有解析到有效课程行")
        if (termCode == null) termCode = extractTermCodeFromText(fileName)
        return ScheduleParseResult(termCode, null, null, courses, warnings, isFlatCsv = true)
    }

    private fun parseGrid(grid: TableGrid, fileName: String): ScheduleParseResult {
        val warnings = mutableListOf<String>()
        val infoMessages = mutableListOf<String>()

        // 星期表头
        var headerRow = -1
        var dayCols = mapOf<Int, Int>()
        var bestCount = 0
        for (r in 0 until minOf(grid.rowCount, 40)) {
            val map = LinkedHashMap<Int, Int>()
            for (c in 0 until grid.columnCount) {
                val d = parseDayHeader(grid.rawAt(r, c))
                if (d != null && d !in map) map[d] = c
            }
            if (map.size >= 3 && map.size > bestCount) {
                bestCount = map.size
                headerRow = r
                dayCols = map
            }
        }
        if (headerRow < 0) {
            throw TableFormatException("未找到星期表头（如“星期一”～“星期日”）。若导入的是明细列表，请确保表头含“课程名称、星期、周次、开始节次/节次”。")
        }

        var termCode: String? = null
        var className: String? = null
        var major: String? = null
        val topText = buildString {
            for (r in 0 until minOf(grid.rowCount, headerRow + 1)) {
                for (c in 0 until grid.columnCount) {
                    val v = grid.rawAt(r, c).trim()
                    if (v.isNotEmpty()) append(v).append(' ')
                }
            }
        }
        termCode = Regex("""学年学期\s*[：:]\s*(\d{4}\s*-\s*\d{4}\s*-\s*\d+)""").find(topText)
            ?.let { extractTermCode(it.groupValues[1]) } ?: extractTermCodeFromText(topText) ?: extractTermCodeFromText(fileName)
        className = Regex("""班级\s*[：:]\s*([^\s]+)""").find(topText)?.groupValues?.get(1)
        major = Regex("""专业\s*[：:]\s*([^\s]+)""").find(topText)?.groupValues?.get(1)

        val minDayCol = dayCols.values.minOrNull() ?: 1
        fun bigPeriodOfRow(r: Int): Int? {
            for (c in 0 until minDayCol) {
                val text = grid.rawAt(r, c).replace(" ", "")
                if (text.isEmpty()) continue
                val m = BIG_PERIOD_RE.find(text)
                if (m != null) {
                    val num = parseChineseNumber(m.groupValues[1])
                    if (num != null) return num
                }
            }
            return null
        }

        val builders = LinkedHashMap<String, CourseAccumulator>()
        val rowsWithTime = HashSet<Int>()

        for (r in (headerRow + 1) until grid.rowCount) {
            val rowBigPeriod = bigPeriodOfRow(r)
            for ((day, col) in dayCols) {
                if (grid.isMergedNonAnchor(r, col)) continue
                val raw = grid.rawAt(r, col)
                if (raw.isBlank()) continue
                val linesRaw = raw.replace("\r\n", "\n").replace('\r', '\n')
                    .split(Regex("\n[ \t]*\n+"))
                    .map { it.trim() }.filter { it.isNotEmpty() }

                val hasAnyTime = linesRaw.any { extractTime(it) != null }
                if (!hasAnyTime && rowBigPeriod == null) {
                    // 可能是底部备注，留到备注统一处理
                    continue
                }

                val blocks = if (linesRaw.size == 1) listOf(linesRaw[0]) else linesRaw
                for (block in blocks) {
                    val lines = block.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    if (lines.isEmpty()) continue
                    val ti = lines.indexOfFirst { extractTime(it) != null }
                    if (ti < 0) {
                        // 有大节标签但没写 [xx节] 的兜底：只有明确含周次文本才解析，不编周次
                        val wkMatch = Regex("""([\d,\-–—~、，\s]+)\s*周""").find(block)
                        if (rowBigPeriod != null && wkMatch != null) {
                            try {
                                val weeks = WeekCodec.parse(wkMatch.groupValues[1] + "周")
                                val start = rowBigPeriod * 2 - 1
                                val s = ParsedSlot(day, start, start + 1, weeks, null, null, null)
                                val name = lines.first().removeSuffix("周").trim()
                                addGridCourse(builders, name, s, null, null, null)
                                rowsWithTime.add(r)
                            } catch (_: Exception) {
                                warnings.add("第 ${r + 1} 行星期${dayCn(day)}「${lines.first()}」周次无法识别，未自动排入，可手动添加")
                            }
                        } else if (hasAnyTime || rowBigPeriod != null) {
                            warnings.add("第 ${r + 1} 行星期${dayCn(day)}的单元格缺少明确周次/节次，未自动排入（原文：${lines.first().take(24)}）")
                        }
                        continue
                    }

                    val tp = extractTime(lines[ti])!!
                    var headerLines = lines.subList(0, ti)
                    if (headerLines.isEmpty()) {
                        warnings.add("第 ${r + 1} 行星期${dayCn(day)}的时间前未找到课程名称，已跳过")
                        continue
                    }
                    val courseName = headerLines[0].trim()
                    var rest = headerLines.drop(1)
                    var groupLabel: String? = null
                    if (rest.isNotEmpty()) {
                        val p = rest[0].replace('（', '(').replace('）', ')').trim()
                        if (p.length >= 2 && p.startsWith("(") && p.endsWith(")") && !p.contains("周")) {
                            groupLabel = p.substring(1, p.length - 1).trim().ifBlank { null }
                            rest = rest.drop(1)
                        }
                    }
                    val teacher = rest.joinToString(" ").ifBlank { null }
                    val room = normalizeRoom(lines.drop(ti + 1).filter { extractTime(it) == null }.joinToString(" "))

                    if (rowBigPeriod != null && tp.start != rowBigPeriod * 2 - 1) {
                        warnings.add("第 ${r + 1} 行星期${dayCn(day)}「$courseName」左侧为第 ${rowBigPeriod} 大节，单元格标注为 [${tp.start}-${tp.end}节]，已按单元格小节数排课，请核对")
                    }
                    val slot = ParsedSlot(day, tp.start, tp.end, tp.weeks, room, teacher, groupLabel)
                    addGridCourse(builders, courseName, slot, groupLabel, teacher, null)
                    rowsWithTime.add(r)
                }
            }
        }

        // 底部备注解析：用 rawAt 且跳过合并非锚点，避免 B9:H9 合并文本重复 7 次
        data class NoteAccum(val name: String, val teachers: LinkedHashSet<String> = LinkedHashSet(), val weeks: MutableSet<Int> = sortedSetOf())
        val notes = LinkedHashMap<String, NoteAccum>()

        for (r in (headerRow + 1) until grid.rowCount) {
            if (r in rowsWithTime) continue
            val rawParts = (0 until grid.columnCount)
                .filter { !grid.isMergedNonAnchor(r, it) }
                .map { grid.rawAt(r, it).trim() }
                .filter { it.isNotEmpty() }
            if (rawParts.isEmpty()) continue
            val joined = rawParts.joinToString("；")
                .replaceFirst(Regex("""^(备注|说明|附注)\s*[：:]?\s*"""), "")
            for (seg in joined.split(Regex("[;；]+"))) {
                val item = seg.replace(Regex("\\s+"), " ").trim().removePrefix("：").removePrefix(":").trim()
                if (item.isEmpty()) continue
                val m = FOOTER_ITEM_RE.matchEntire(item)
                if (m != null) {
                    val cname = m.groupValues[1].trim()
                    val teacher = m.groupValues[2].trim()
                    val wText = m.groupValues[3].replace(" ", "")
                    try {
                        val weeks = WeekCodec.parse(wText + "周")
                        val key = TextNorm.name(cname)
                        val na = notes.getOrPut(key) { NoteAccum(cname) }
                        if (teacher.isNotBlank()) na.teachers.add(teacher)
                        na.weeks.addAll(weeks)
                    } catch (e: Exception) {
                        warnings.add("底部备注「$item」的周次解析失败：${e.message}")
                    }
                } else if (item.isNotBlank()) {
                    infoMessages.add("表尾文字未作为课程时段：「$item」")
                }
            }
        }

        for ((key, na) in notes) {
            val existing = builders[key]
            if (existing != null) {
                val gridWeeks = existing.slots.values.flatMap { it.weeks }.toSet()
                val extra = na.weeks - gridWeeks
                if (extra.isEmpty()) {
                    infoMessages.add("底部备注「${na.name}」（${WeekCodec.formatRanges(na.weeks)}周）已包含在网格课程中，自动去重")
                } else {
                    infoMessages.add("底部备注「${na.name}」的 ${WeekCodec.formatRanges(extra)} 周未出现在网格时段中，已加入该课的集中实践周次（时间待定，可手动补充）")
                    existing.unscheduledWeeks.addAll(extra)
                }
            } else {
                val acc = CourseAccumulator(na.name, key, CourseOrigin.FOOTER_NOTE)
                acc.unscheduledWeeks.addAll(na.weeks)
                if (na.teachers.isNotEmpty()) {
                    acc.teachers.add(na.teachers.joinToString("、"))
                }
                acc.noteParts.add("来自课表底部备注，未指定固定星期与节次")
                builders[key] = acc
            }
        }

        val courses = builders.values.map { it.build() }
        if (courses.isEmpty()) {
            throw TableFormatException("识别到星期表头，但没有从网格或底部备注解析出任何课程，请检查文件格式")
        }
        return ScheduleParseResult(termCode, className, major, courses, warnings, isFlatCsv = false, infoMessages = infoMessages)
    }

    /**
     * 教室名称规范化（仅作用于导入解析，手动填写的不改动）。
     * 东电西区「电动大楼」（电气学院 A 座、能动学院 B 座）在学校楼宇网络列表等写法中也叫「动电大楼」，
     * 校内习惯称「电动大楼」；导入时统一为「电动大楼」（兼容“动电大楼A317”等带房间号后缀的写法）。
     */
    internal fun normalizeRoom(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return trimmed.replace("动电大楼", "电动大楼")
    }

    private fun addGridCourse(
        builders: MutableMap<String, CourseAccumulator>,
        name: String,
        slot: ParsedSlot,
        groupLabel: String?,
        teacher: String?,
        code: String?
    ) {
        val key = TextNorm.name(name)
        val acc = builders.getOrPut(key) { CourseAccumulator(name, key, CourseOrigin.GRID) }
        acc.slots.putIfAbsent(slot.identityKey, slot)
        groupLabel?.takeIf { it.isNotBlank() }?.let { acc.groupLabels.add(it) }
        teacher?.takeIf { it.isNotBlank() }?.let { acc.teachers.add(it) }
        code?.takeIf { it.isNotBlank() }?.let { if (acc.courseCode == null) acc.courseCode = it }
    }

    private fun extractTime(line: String): TimeParts? {
        TIME_RANGE_RE.find(line)?.let { m ->
            val w = parseTimeWeeks(m.groupValues[1], m.groupValues[2]) ?: return null
            val s = m.groupValues[3].toIntOrNull() ?: return null
            val e = m.groupValues[4].toIntOrNull() ?: return null
            return if (s in 1..40 && e in s..40) TimeParts(w, s, e) else null
        }
        TIME_SINGLE_RE.find(line)?.let { m ->
            val w = parseTimeWeeks(m.groupValues[1], m.groupValues[2]) ?: return null
            val s = m.groupValues[3].toIntOrNull() ?: return null
            return if (s in 1..40) TimeParts(w, s, s) else null
        }
        TIME_BARE_RE.find(line)?.let { m ->
            val w = try { WeekCodec.parse(m.groupValues[1] + "周") } catch (_: Exception) { return null }
            val s = m.groupValues[2].toIntOrNull() ?: return null
            val e = m.groupValues[3].toIntOrNull() ?: return null
            return if (s in 1..40 && e in s..40) TimeParts(w, s, e) else null
        }
        return null
    }

    private fun parseTimeWeeks(expr: String, parityToken: String): Set<Int>? {
        val suffix = when {
            parityToken.startsWith("单") -> "单"
            parityToken.startsWith("双") -> "双"
            else -> ""
        }
        return try { WeekCodec.parse(expr + suffix + "周") } catch (_: Exception) { null }
    }

    private fun parseDayHeader(text: String): Int? {
        val t = text.replace(" ", "").replace("　", "").trim()
        if (t.isEmpty() || t.length > 12) return null
        return parseDayValue(t)
    }

    fun parseDayValue(text: String): Int? {
        val t = text.replace(" ", "").trim()
        val m = Regex("""(?:星期|周|礼拜)([一二三四五六日天])""").find(t)
        if (m != null) {
            return when (m.groupValues[1]) {
                "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5; "六" -> 6
                "日", "天" -> 7
                else -> null
            }
        }
        return t.toIntOrNull()?.takeIf { it in 1..7 }
    }

    private fun dayCn(day: Int): String = when (day) {
        1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"; 6 -> "六"; 7 -> "日"; else -> "$day"
    }

    private fun parseChineseNumber(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        val map = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        if (s == "十") return 10
        if (s.startsWith("十") && s.length == 2) return 10 + (map[s[1]] ?: return null)
        if (s.endsWith("十") && s.length == 2) return (map[s[0]] ?: return null) * 10
        if (s.length == 3 && s[1] == '十') return (map[s[0]] ?: return null) * 10 + (map[s[2]] ?: return null)
        return map[singleChar(s)]
    }

    private fun singleChar(s: String): Char = s.firstOrNull() ?: ' '

    private fun extractTermCode(text: String): String? =
        TERM_CODE_RE.find(text)?.value?.replace(Regex("\\s+"), "")

    private fun extractTermCodeFromText(text: String): String? = extractTermCode(text)

    private fun parseCredit(text: String): Double? {
        val cleaned = text.replace("学分", "").replace("分", "").trim()
        return cleaned.toDoubleOrNull()?.takeIf { it >= 0.0 }
    }
}
