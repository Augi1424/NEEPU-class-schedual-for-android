package com.augi.schedule.domain

import java.math.BigDecimal

/**
 * 学分匹配规则（v0.1.2 起不再区分“已修/未修”）：
 * 1. 培养方案中所有同名且学分非空的记录放入同一个候选池（完全忽略完成情况）；
 * 2. 候选池学分全部相同 -> 视为同一门课，直接取该学分（同名不同编号也合并）；
 * 3. 学分数不同 -> 按相对学期(+50)与总学时(完全相等+40，差<=2加15，实践环节不比学时)打分，
 *    最高分对应唯一学分且严格领先、分数 >= 50 才自动定；
 * 4. 学分不同且打分拉不开差距 -> AMBIGUOUS，预选排序第一供预览确认，并列出全部候选供手选；
 * 5. 严格区分 null（培养方案未收录/学分缺失）与真实 0.0 学分，绝不编造学分。
 */
object CreditMatcher {
    data class Options(
        val relativeTerm: Int? = null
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

    fun match(course: ParsedCourse, plan: List<PlanCourseDraft>, options: Options = Options()): CreditMatchResult {
        val key = TextNorm.name(course.name)
        val pool = plan.filter { TextNorm.name(it.name) == key && it.credit != null }
        if (pool.isEmpty()) {
            return CreditMatchResult(
                status = CreditMatchStatus.NOT_IN_PLAN,
                credit = null,
                representative = null,
                candidateCredits = emptyList(),
                candidates = emptyList(),
                reason = "培养方案未收录同名课程（或同名记录学分均为空），请在预览/详情手动填写，或在学分库手动添加课程与学分"
            )
        }

        val distinctCredits = pool.mapNotNull { it.credit }.distinctBy { creditKey(it) }.sorted()
        val candidatesAll = pool.map { row ->
            val (sc, ex) = scoreRow(row, course, options.relativeTerm)
            CreditCandidate(row, sc, row.credit!!, ex)
        }.sortedWith(candidateComparator())

        if (distinctCredits.size == 1) {
            val value = distinctCredits[0]
            val rep = chooseRepresentative(pool, value, course, options.relativeTerm)
            val status = if (pool.size > 1) CreditMatchStatus.AUTO_SAME_CREDIT else CreditMatchStatus.AUTO_UNIQUE
            val reason = if (pool.size > 1) {
                "同名记录共 ${pool.size} 条、学分均为 ${CreditFormat.format(value)}，按同一门课处理"
            } else {
                "培养方案唯一同名项（第${pTermText(rep?.openTerms)}学期，${CreditFormat.format(value)} 学分）"
            }
            return CreditMatchResult(status, value, rep, listOf(value), candidatesAll, reason)
        }

        val topScore = candidatesAll.first().score
        val topCandidates = candidatesAll.filter { it.score == topScore }
        val topCreditKeys = topCandidates.map { creditKey(it.creditValue) }.toSet()
        val nextLowerScore = candidatesAll.firstOrNull { it.score < topScore }?.score

        val canAuto = topCreditKeys.size == 1 && topScore > (nextLowerScore ?: Int.MIN_VALUE) && topScore >= 50
        if (canAuto) {
            val bestCredit = topCandidates.first().creditValue
            val rep = chooseRepresentative(pool, bestCredit, course, options.relativeTerm)
            val reason = buildString {
                append("同名候选学分不同，已按规则打分匹配：")
                append(describeCandidate(topCandidates.first(), options.relativeTerm, course.inferredHours))
                append("；其余可选学分 ${distinctCredits.joinToString(" / ") { CreditFormat.format(it) }}")
            }
            return CreditMatchResult(
                status = CreditMatchStatus.AUTO_SCORED,
                credit = bestCredit,
                representative = rep,
                candidateCredits = distinctCredits,
                candidates = candidatesAll,
                reason = reason
            )
        }

        val suggested = candidatesAll.first()
        val rep = chooseRepresentative(pool, suggested.creditValue, course, options.relativeTerm)
        val reason = buildString {
            append("同名记录存在多种学分且无法唯一判定；已预选 ${CreditFormat.format(suggested.creditValue)}，请核对。可选：")
            append(candidatesAll.take(4).joinToString("；") { describeCandidate(it, options.relativeTerm, course.inferredHours) })
        }
        return CreditMatchResult(
            status = CreditMatchStatus.AMBIGUOUS,
            credit = suggested.creditValue,
            representative = rep,
            candidateCredits = distinctCredits,
            candidates = candidatesAll,
            reason = reason
        )
    }

    private fun candidateComparator(): Comparator<CreditCandidate> =
        compareByDescending<CreditCandidate> { it.score }
            .thenBy { if (it.exactHoursMatch) 0 else 1 }
            .thenBy { c -> c.planCourse.sourceRow }

    private fun chooseRepresentative(
        candidatesPool: List<PlanCourseDraft>,
        credit: Double?,
        course: ParsedCourse,
        relativeTerm: Int?
    ): PlanCourseDraft? {
        val pool = if (credit != null) {
            candidatesPool.filter { it.credit != null && creditKey(it.credit) == creditKey(credit) }
        } else candidatesPool
        if (pool.isEmpty()) return null
        return pool.maxWithOrNull(
            compareBy<PlanCourseDraft> { p ->
                var s = 0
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
        if (p.courseCode.isNotBlank()) parts.add("编号${p.courseCode}")
        if (p.openTerms.isNotEmpty()) parts.add("学期${p.openTerms.joinToString(",")}")
        if (p.totalHours != null && !isPracticeRow(p)) {
            parts.add("学时${CreditFormat.format(p.totalHours)}" + if (kotlin.math.abs(p.totalHours - inferredHours) < 1e-6) "(吻合)" else "")
        }
        if (relativeTerm != null && relativeTerm in p.openTerms) parts.add("学期吻合")
        return parts.joinToString("·")
    }

    private fun pTermText(terms: Set<Int>?): String = terms?.joinToString(",")?.ifEmpty { "?" } ?: "?"
}
