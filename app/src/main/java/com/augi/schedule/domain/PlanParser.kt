package com.augi.schedule.domain

object PlanParser {
    private val termAliases = listOf("开设学期", "开课学期", "学期")

    fun parse(grid: TableGrid): PlanParseResult {
        var headerRow = -1
        var cols = mapOf<String, Int>()

        for (r in 0 until minOf(grid.rowCount, 30)) {
            val map = HashMap<String, Int>()
            for (c in 0 until grid.columnCount) {
                val h = TextNorm.header(grid.rawAt(r, c))
                if (h.isEmpty()) continue
                when {
                    h == "课程体系" -> map.putIfAbsent("category", c)
                    h == "选课组" -> map.putIfAbsent("group", c)
                    h in listOf("课程编号", "课程代码") -> map.putIfAbsent("code", c)
                    h in listOf("课程名称", "课程名") -> map.putIfAbsent("name", c)
                    h == "完成情况" -> map.putIfAbsent("status", c)
                    h == "课程性质" -> map.putIfAbsent("nature", c)
                    h == "课程属性" -> map.putIfAbsent("attr", c)
                    h == "学分" -> map.putIfAbsent("credit", c)
                    h == "讲课学时" -> map.putIfAbsent("lecture", c)
                    h == "实践学时" -> map.putIfAbsent("practice", c)
                    h == "上机学时" -> map.putIfAbsent("computer", c)
                    h == "实验学时" -> map.putIfAbsent("lab", c)
                    h == "其他学时" -> map.putIfAbsent("other", c)
                    h == "总学时" -> map.putIfAbsent("total", c)
                    termAliases.contains(h) -> map.putIfAbsent("term", c)
                }
            }
            if (map.containsKey("code") && map.containsKey("name") && map.containsKey("credit")) {
                headerRow = r
                cols = map
                break
            }
        }

        if (headerRow < 0) {
            throw TableFormatException("未识别到培养方案表头（需包含“课程编号、课程名称、学分”列），请不要把个人课表当作培养方案导入")
        }

        val titleLines = (0 until headerRow).map { r ->
            (0 until grid.columnCount).mapNotNull { c ->
                val v = grid.rawAt(r, c).trim()
                v.takeIf { it.isNotEmpty() }
            }.joinToString(" ")
        }.filter { it.isNotBlank() }
        val title = titleLines.firstOrNull() ?: ""
        val cohortYear = Regex("""(\d{4})\s*级""").find(titleLines.joinToString(" "))?.groupValues?.get(1)?.toIntOrNull()

        fun col(key: String, r: Int): String = cols[key]?.let { grid.rawAt(r, it).trim() } ?: ""
        fun num(key: String, r: Int): Double? {
            val raw = col(key, r).replace("学时", "").trim()
            return raw.toDoubleOrNull()?.takeIf { it >= 0.0 }
        }

        val courses = ArrayList<PlanCourseDraft>()
        val warnings = ArrayList<String>()
        var currentCategory = ""
        var skippedSummary = 0

        for (r in (headerRow + 1) until grid.rowCount) {
            val aText = col("category", r)
            val code = col("code", r)
            val name = col("name", r)
            val status = col("status", r)

            if (code == "课程编号" && name == "课程名称") continue

            if (code.isEmpty() && name.isEmpty()) {
                if (aText.contains("应修")) {
                    currentCategory = aText.substringBefore("（").substringBefore("(").trim()
                }
                if (aText == "小计" || aText == "合计" || aText.startsWith("小计") || aText.startsWith("合计")) {
                    skippedSummary++
                }
                continue
            }

            if (aText == "小计" || aText == "合计" || name == "小计" || name == "合计") {
                skippedSummary++
                continue
            }
            if (code.isEmpty() || name.isEmpty()) {
                skippedSummary++
                continue
            }

            val credit = num("credit", r)
            if (credit == null) {
                warnings.add("第 ${r + 1} 行「$name」学分格为空或不是数字，已保留记录但不自动填学分")
            }

            courses.add(
                PlanCourseDraft(
                    categoryGroup = currentCategory.ifEmpty { col("category", r) },
                    courseCode = code,
                    name = name.replace(Regex("\\s+"), " ").trim(),
                    credit = credit,
                    lectureHours = num("lecture", r),
                    practiceHours = num("practice", r),
                    computerHours = num("computer", r),
                    labHours = num("lab", r),
                    otherHours = num("other", r),
                    totalHours = num("total", r),
                    openTerms = WeekCodec.parseTermSet(col("term", r)),
                    courseNature = col("nature", r),
                    courseAttribute = col("attr", r),
                    completionStatus = status,
                    sourceRow = r + 1
                )
            )
        }

        if (courses.isEmpty()) {
            throw TableFormatException("培养方案表头存在，但未解析到任何有效课程明细行")
        }
        return PlanParseResult(title, cohortYear, courses, skippedSummary, warnings)
    }
}
