package com.augi.schedule.domain

import java.math.BigDecimal

/**
 * 学分匹配规则（严格对应需求）：
 * 1. 优先在未修（completionStatus 不以“已修”开头）池中找同名项；
 * 2. 未修同名项学分全部相同 -> 视为同一门课，直接用该学分；
 * 3. 未修学分不同 -> 按相对学期(+50)与总学时(完全相等+40，差<=2加15)打分，唯一且明显高于次高分才自动定；
 * 4. 全部同名项均已修 -> 默认回退已修池执行同样规则，并明确标注为“已修回退（本学期已结课出分可能）”；
 *    若开启 strictExcludeCompleted，则不自动回退，仅把已修学分列作手动候选供用户选择；
 * 5. 区分 null（未匹配）与真实 0.0 学分；培养方案未收录则不编造。
 */
object CreditMatcher {
    data class Options(
        val relativeTerm: Int? = null,
        val strictExcludeCompleted: Boolean = false
    )

    private fun creditKey(v: Double): BigDecimal = BigDecimal.valueOf(v).stripTrailingZeros()

    private fun isPracticeRow(p: PlanCourseDraft): Boolean =
        p.courseNature.contains("实践") || p.categoryGroup.contains("实践")

    private fun hoursMatchExact(p: PlanCourseDraft, course: ParsedCourse): Boolean {
        if (isPracticeRow(p)) return false
        val total = p.totalHours ?: return false
        if (course.inferredHours <= 0) return false
        return kotlin.math.abs(total - course.inferredHours.toDouble()) < 1e-6
    }

    private fun scoreRow(p: PlanCourseDraft, course: ParsedCourse, relativeTerm: Int?): Pair<Int, Boolean> {
        var score = 0
        if (relativeTerm != null && relativeTerm in p.openTerms) score += 50
        var exact = false
        if (!isPracticeRow(p) && course.inferredHours > 0) {
            val total = p.totalHours
            if (total != null) {
                val diff = kotlin.math.abs(total - course.inferredHours.toDouble())
                if (diff < 1e-6) { score += 40; exact = true }
                else if (diff <= 2.0) score += 15
            }
        }
        return Pair(score, exact)
    }

    fun match(course: ParsedCourse, plan: List<PlanCourseDraft>, options: Options): CreditMatchResult {
        val key = TextNorm.name(course.name)
        val sameName = plan.filter { TextNorm.name(it.name) == key && it.credit != null }
        if (sameName.isEmpty()) {
            return CreditMatchResult(
                status = CreditMatchStatus.NOT_IN_PLAN,
                credit = null,
                representative = null,
                candidateCredits = emptyList(),
                candidates = emptyList(),
                reason = "培养方案未收录同名课程（可能是公选课或方案外课程），请手动填写学分"
            )
        }

        val uncompleted = sameName.filter { !it.isCompleted }
        val completed = sameName.filter { it.isCompleted }

        val pool: List<PlanCourseDraft>
        val isFallback: Boolean
        when {
            uncompleted.isNotEmpty() -> {
                pool = uncompleted
                isFallback = false
            }
            options.strictExcludeCompleted -> {
                val opts = completed.map { row ->
                    val (sc, ex) = scoreRow(row, course, options.relativeTerm)
                    CreditCandidate(row, sc, row.credit!!, ex)
                }.sortedWith(candidateComparator())
                return CreditMatchResult(
                    status = CreditMatchStatus.ALL_COMPLETED_EXCLUDED,
                    credit = null,
                    representative = null,
                    candidateCredits = completed.mapNotNull { it.credit }.distinctBy { creditKey(it) }.sorted(),
                    candidates = opts,
                    reason = "同名记录均已标“已修”，且已开启“完全排除已修记录”。未自动填入，可在下方手动选择或输入。"
                )
            }
            else -> {
                pool = completed
                isFallback = true
            }
        }

        val distinctCredits = pool.mapNotNull { it.credit }.distinctBy { creditKey(it) }.sorted()
        val representative = chooseRepresentative(
            allSameName = sameName,
            credit = null,
            candidatesPool = pool,
            course = course,
            relativeTerm = options.relativeTerm,
            preferUncompleted = !isFallback
        )

        if (distinctCredits.size == 1) {
            val value = distinctCredits[0]
            val rep = representative
            val status = when {
                isFallback -> CreditMatchStatus.COMPLETED_FALLBACK
                pool.size > 1 -> CreditMatchStatus.AUTO_SAME_CREDIT
                else -> CreditMatchStatus.AUTO_UNIQUE
            }
            val reason = when {
                isFallback && pool.size > 1 -> "同名已修项学分均为 ${CreditFormat.format(value)}，按同一学分参考填入（同名课程均已修，可能为本学期早结课已出分）"
                isFallback -> "同名项均已修，唯一学分 ${CreditFormat.format(value)}，参考填入（该课可能已提前结课出分）"
                pool.size > 1 -> "未修同名记录共 ${pool.size} 条、学分均为 ${CreditFormat.format(value)}，按同一门课处理"
                else -> "培养方案唯一未修同名项（第${pTermText(rep?.openTerms)}学期，${CreditFormat.format(value)} 学分）"
            }
            val candidates = pool.map { row ->
                val (sc, ex) = scoreRow(row, course, options.relativeTerm)
                CreditCandidate(row, sc, value, ex)
            }
            return CreditMatchResult(status, value, rep, listOf(value), candidates, reason)
        }

        // 学分不唯一：打分
        val scored = pool.map { row ->
            val (sc, ex) = scoreRow(row, course, options.relativeTerm)
            CreditCandidate(row, sc, row.credit!!, ex)
        }.sortedWith(candidateComparator())

        val topScore = scored.first().score
        val topCandidates = scored.filter { it.score == topScore }
        val topCreditKeys = topCandidates.map { creditKey(it.creditValue) }.toSet()
        val nextLowerScore = scored.firstOrNull { it.score < topScore }?.score

        val canAuto = topCreditKeys.size == 1 && topScore > (nextLowerScore ?: Int.MIN_VALUE) && topScore >= 50
        if (canAuto) {
            val bestCredit = topCandidates.first().creditValue
            val rep = chooseRepresentative(sameName, bestCredit, pool, course, options.relativeTerm, !isFallback)
            val status = if (isFallback) CreditMatchStatus.COMPLETED_FALLBACK else CreditMatchStatus.AUTO_SCORED
            val reason = buildString {
                if (isFallback) append("同名项均已修（可能本学期已结课出分），已回退已修记录：")
                else append("未修同名候选学分不同，已按规则匹配：")
                append(describeCandidate(topCandidates.first(), options.relativeTerm, course.inferredHours))
                append("；其余可选学分 ${distinctCredits.joinToString(" / ") { CreditFormat.format(it) }}")
            }
            return CreditMatchResult(
                status = status,
                credit = bestCredit,
                representative = rep,
                candidateCredits = distinctCredits,
                candidates = scored,
                reason = reason
            )
        }

        // 无法可靠唯一判定：预选最高分，但要求用户在预览确认
        val suggested = scored.first()
        val rep = chooseRepresentative(sameName, suggested.creditValue, pool, course, options.relativeTerm, !isFallback)
        val reason = buildString {
            if (isFallback) append("同名已修记录学分不同且分数接近；")
            else append("未修同名记录存在多种学分且无法唯一判定；")
            append("已预选 ${CreditFormat.format(suggested.creditValue)}，请核对。可选：")
            append(scored.take(4).joinToString("；") { describeCandidate(it, options.relativeTerm, course.inferredHours) })
        }
        return CreditMatchResult(
            status = CreditMatchStatus.AMBIGUOUS,
            credit = suggested.creditValue,
            representative = rep,
            candidateCredits = distinctCredits,
            candidates = scored,
            reason = reason
        )
    }

    private fun candidateComparator(): Comparator<CreditCandidate> =
        compareByDescending<CreditCandidate> { it.score }
            .thenBy { if (it.exactHoursMatch) 0 else 1 }
            .thenBy { c -> c.planCourse.sourceRow }

    private fun chooseRepresentative(
        allSameName: List<PlanCourseDraft>,
        credit: Double?,
        candidatesPool: List<PlanCourseDraft>,
        course: ParsedCourse,
        relativeTerm: Int?,
        preferUncompleted: Boolean
    ): PlanCourseDraft? {
        val pool = if (credit != null) {
            allSameName.filter { it.credit != null && creditKey(it.credit) == creditKey(credit) }
        } else candidatesPool
        if (pool.isEmpty()) return null
        return pool.maxWithOrNull(
            compareBy<PlanCourseDraft> { p ->
                var s = 0
                if (p.isCompleted != preferUncompleted) s += 0 else s += 8
                if (relativeTerm != null && relativeTerm in p.openTerms) s += 20
                if (hoursMatchExact(p, course)) s += 10
                s
            }.thenBy { -it.sourceRow }
        )
    }

    private fun describeCandidate(c: CreditCandidate, relativeTerm: Int?, inferredHours: Int): String {
        val p = c.planCourse
        val parts = mutableListOf<String>()
        parts.add("${CreditFormat.format(c.creditValue)}学分")
        if (p.openTerms.isNotEmpty()) parts.add("学期${p.openTerms.joinToString(",")}")
        if (p.totalHours != null && !isPracticeRow(p)) {
            parts.add("学时${CreditFormat.format(p.totalHours)}" + if (kotlin.math.abs(p.totalHours - inferredHours) < 1e-6) "(吻合)" else "")
        }
        if (p.isCompleted) parts.add("已修") else parts.add("未修")
        if (relativeTerm != null && relativeTerm in p.openTerms) parts.add("学期吻合")
        return parts.joinToString("·")
    }

    private fun pTermText(terms: Set<Int>?): String = terms?.joinToString(",")?.ifEmpty { "?" } ?: "?"
}
