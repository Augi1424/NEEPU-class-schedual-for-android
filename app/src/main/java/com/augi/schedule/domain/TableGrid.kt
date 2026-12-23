package com.augi.schedule.domain

/** 合并单元格范围，行列从 0 开始，右下边界为闭区间。 */
data class CellSpan(
    val startRow: Int,
    val endRow: Int,
    val startCol: Int,
    val endCol: Int
)

class TableGrid(
    val rows: List<List<String>>,
    val merges: List<CellSpan> = emptyList()
) {
    val rowCount: Int get() = rows.size
    val columnCount: Int
        get() = maxOf(
            rows.maxOfOrNull { it.size } ?: 0,
            merges.maxOfOrNull { it.endCol + 1 } ?: 0
        )

    private val spanLookup: Map<Pair<Int, Int>, CellSpan> by lazy {
        val map = HashMap<Pair<Int, Int>, CellSpan>()
        for (span in merges) {
            for (r in span.startRow..span.endRow) {
                for (c in span.startCol..span.endCol) {
                    map[r to c] = span
                }
            }
        }
        map
    }

    fun rawAt(r: Int, c: Int): String {
        if (r < 0 || c < 0) return ""
        return rows.getOrNull(r)?.getOrNull(c) ?: ""
    }

    fun spanAt(r: Int, c: Int): CellSpan? = spanLookup[r to c]

    fun isMergedNonAnchor(r: Int, c: Int): Boolean {
        val s = spanAt(r, c) ?: return false
        return s.startRow != r || s.startCol != c
    }

    fun valueAt(r: Int, c: Int): String {
        val raw = rawAt(r, c)
        if (raw.isNotBlank()) return raw
        val s = spanAt(r, c) ?: return raw
        return rawAt(s.startRow, s.startCol)
    }

    companion object {
        fun fromStringRows(rows: List<List<String>>): TableGrid = TableGrid(rows.map { it.toList() })
    }
}
