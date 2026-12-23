package com.augi.schedule.domain

/**
 * 周次解析与无损编码。
 * 数据库保存有序逗号分隔整数集合，避免区间压缩导致单双周语义丢失。
 */
object WeekCodec {
    private val rangePart = Regex("""^(\d+)(?:-(\d+))?$""")

    fun parse(raw: String): Set<Int> {
        var text = raw
            .replace('（', '(').replace('）', ')')
            .replace('【', '[').replace('】', ']')
            .replace('～', '~').replace('~', '-').replace('–', '-').replace('—', '-').replace('－', '-')
            .replace('，', ',').replace('、', ',')
            .replace("周", "")
            .replace("第", "")
            .replace(" ", "")
            .trim()
        if (text.isEmpty()) throw IllegalArgumentException("周次为空")

        val odd = text.contains('单') || text.contains('奇')
        val even = text.contains('双') || text.contains('偶')
        if (odd && even) throw IllegalArgumentException("周次不能同时指定单周和双周：$raw")

        text = text
            .replace("(", "").replace(")", "")
            .replace("[", "").replace("]", "")
            .replace("单", "").replace("双", "").replace("奇", "").replace("偶", "")
            .trim(',')

        val result = sortedSetOf<Int>()
        val parts = text.split(',').filter { it.isNotBlank() }
        if (parts.isEmpty()) throw IllegalArgumentException("无法解析周次：$raw")
        for (part in parts) {
            val m = rangePart.matchEntire(part) ?: throw IllegalArgumentException("无法识别周次片段“$part”（原文：$raw）")
            val a = m.groupValues[1].toInt()
            val b = (m.groupValues[2].takeIf { it.isNotEmpty() } ?: m.groupValues[1]).toInt()
            val lo = minOf(a, b)
            val hi = maxOf(a, b)
            if (lo < 1 || hi > 60) throw IllegalArgumentException("周次需在 1～60 之间：$part")
            for (w in lo..hi) {
                when {
                    odd && w % 2 != 1 -> Unit
                    even && w % 2 != 0 -> Unit
                    else -> result.add(w)
                }
            }
        }
        if (result.isEmpty()) throw IllegalArgumentException("周次展开后为空：$raw")
        return result
    }

    fun encode(weeks: Set<Int>): String = weeks.sorted().joinToString(",")

    fun decode(csv: String?): Set<Int> {
        if (csv.isNullOrBlank()) return emptySet()
        return csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..60 }.toSortedSet()
    }

    fun formatRanges(weeks: Set<Int>, separator: String = "、"): String {
        val list = weeks.sorted()
        if (list.isEmpty()) return ""
        if (list.size >= 3 && list.zipWithNext().all { (a, b) -> b - a == 2 }) {
            val tag = if (list.first() % 2 == 1) "单" else "双"
            return "${list.first()}-${list.last()}($tag)"
        }
        val pieces = mutableListOf<String>()
        var start = list.first()
        var prev = start
        for (i in 1..list.size) {
            val cur = list.getOrNull(i)
            if (cur != null && cur == prev + 1) {
                prev = cur
            } else {
                pieces += if (start == prev) "$start" else "$start-$prev"
                if (cur != null) {
                    start = cur
                    prev = cur
                }
            }
        }
        return pieces.joinToString(separator)
    }

    fun parseTermSet(raw: String): Set<Int> {
        if (raw.isBlank()) return emptySet()
        val normalized = raw.replace('，', ',').replace('、', ',').replace('；', ',').replace(';', ',')
            .replace('–', '-').replace('—', '-').replace('~', '-')
        val out = sortedSetOf<Int>()
        for (token in normalized.split(',', ' ', '\n', '\t')) {
            val t = token.trim()
            if (t.isEmpty()) continue
            if (t.contains('-')) {
                val parts = t.split('-').mapNotNull { it.trim().toIntOrNull() }
                if (parts.size == 2 && parts[0] <= parts[1]) for (i in parts[0]..parts[1]) out.add(i)
            } else {
                t.toIntOrNull()?.let { out.add(it) }
            }
        }
        return out
    }
}

object TextNorm {
    fun name(value: String): String = value
        .replace('\u00A0', ' ')
        .replace(Regex("\\s+"), "")
        .replace('（', '(')
        .replace('）', ')')
        .trim()

    fun header(value: String): String = value
        .replace('\u00A0', ' ')
        .replace(Regex("\\s+"), "")
        .replace('（', '(')
        .replace('）', ')')
        .trim()
}

object CreditFormat {
    fun format(value: Double?): String {
        if (value == null || value.isNaN() || value.isInfinite()) return ""
        if (kotlin.math.abs(value - kotlin.math.floor(value)) < 1e-9) {
            return String.format(java.util.Locale.US, "%.1f", value)
        }
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }
}
