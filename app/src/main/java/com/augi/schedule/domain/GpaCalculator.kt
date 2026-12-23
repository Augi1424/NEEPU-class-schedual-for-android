package com.augi.schedule.domain

import java.util.Locale

/** GPA（加权平均学分绩点）纯计算逻辑：Σ(学分×绩点) ÷ Σ学分，不依赖 Android，便于单测。 */
object GpaCalculator {
    const val MAX_CREDIT = 50.0
    const val MAX_GRADE_POINT = 5.0

    data class RowInput(
        val id: Long,
        val name: String,
        val creditText: String,
        val gradePointText: String
    )

    data class RowEval(
        val id: Long,
        val credit: Double?,
        val gradePoint: Double?,
        val creditError: Boolean,
        val gradePointError: Boolean,
        val included: Boolean,
        val countedCredit: Double,
        val weightedPoints: Double
    )

    data class Summary(
        val totalRows: Int,
        val includedCount: Int,
        val pendingCount: Int,
        val totalCredits: Double,
        val weightedPoints: Double,
        val gpa: Double?
    )

    /** 学分合法范围 0.0～50.0；空白或非法返回 null。 */
    fun parseCredit(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val v = t.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite() || v < 0.0 || v > MAX_CREDIT) return null
        return v
    }

    /** 绩点合法范围 0.0～5.0；空白或非法返回 null。 */
    fun parseGradePoint(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val v = t.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite() || v < 0.0 || v > MAX_GRADE_POINT) return null
        return v
    }

    fun evaluateRow(row: RowInput, countUnfilledAsZero: Boolean): RowEval {
        val credit = parseCredit(row.creditText)
        val gp = parseGradePoint(row.gradePointText)
        val creditError = row.creditText.isNotBlank() && credit == null
        val gradePointError = row.gradePointText.isNotBlank() && gp == null

        // 填了合法绩点（或开启未填按 0 计且绩点栏为空）即纳入统计；学分必须为有效正数才增加分母
        val ready = !creditError && !gradePointError && (
            gp != null || (countUnfilledAsZero && row.gradePointText.isBlank())
        ) && row.creditText.isNotBlank() && credit != null

        val countedCredit = if (ready && credit != null) credit else 0.0
        val weighted = if (ready) countedCredit * (gp ?: 0.0) else 0.0
        return RowEval(
            id = row.id,
            credit = credit,
            gradePoint = gp,
            creditError = creditError,
            gradePointError = gradePointError,
            included = ready,
            countedCredit = countedCredit,
            weightedPoints = weighted
        )
    }

    fun compute(rows: List<RowInput>, countUnfilledAsZero: Boolean = false): Summary {
        val evals = rows.map { evaluateRow(it, countUnfilledAsZero) }
        val included = evals.filter { it.included }
        val totalCredits = included.sumOf { it.countedCredit }
        val weighted = included.sumOf { it.weightedPoints }
        val pending = rows.count { it.gradePointText.isBlank() }
        return Summary(
            totalRows = rows.size,
            includedCount = included.size,
            pendingCount = pending,
            totalCredits = totalCredits,
            weightedPoints = weighted,
            gpa = if (totalCredits > 0.0) weighted / totalCredits else null
        )
    }

    fun formatGpa(gpa: Double?): String =
        if (gpa == null || gpa.isNaN() || gpa.isInfinite()) "—" else String.format(Locale.US, "%.2f", gpa)

    fun formatScore(v: Double): String =
        String.format(Locale.US, "%.2f", v)
}
