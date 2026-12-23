package com.augi.schedule.domain

import jxl.NumberCell
import jxl.Workbook
import java.io.ByteArrayInputStream
import java.math.BigDecimal

class TableFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 按文件魔数而不是扩展名选择读取方式。
 * 不声明任何 Android API，因此可在 JVM 单元测试和手机本地直接运行。
 */
object TableFileReader {
    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    fun read(bytes: ByteArray, fileName: String = ""): TableGrid {
        if (bytes.isEmpty()) throw TableFormatException("所选文件为空")
        if (startsWith(bytes, OLE2_MAGIC)) {
            return readXls(bytes)
        }
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            throw TableFormatException("该文件实际是 .xlsx（Office 压缩包格式），首版请用 Excel/WPS 另存为 .xls 或 .csv 后再导入")
        }
        val text = CsvCodec.decodeBytes(bytes)
        val head = text.trimStart().take(500).lowercase()
        if (head.startsWith("<") && (head.contains("<table") || head.contains("<html") || head.contains("<meta") || head.contains("<tr"))) {
            throw TableFormatException("该 .xls 实际是网页 HTML 表格改后缀。请在 WPS/Excel 中打开后“另存为”标准 .xls，或导出为 .csv")
        }
        val rows = CsvCodec.parse(text)
        if (rows.isEmpty()) throw TableFormatException("CSV 文件中没有有效内容：$fileName")
        return TableGrid(rows)
    }

    fun readXls(bytes: ByteArray): TableGrid {
        val workbook: Workbook = try {
            Workbook.getWorkbook(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            throw TableFormatException("无法解析标准 .xls：文件可能已加密、损坏或非标准格式（${e.message}）", e)
        }
        try {
            val allSheets = workbook.sheets?.toList() ?: emptyList()
            if (allSheets.isEmpty()) throw TableFormatException(".xls 中没有工作表")
            val visible = allSheets.filter { !it.isHidden }
            val candidates = if (visible.isNotEmpty()) visible else allSheets

            fun scoreSheet(index: Int): Int {
                val s = candidates[index]
                var score = minOf(s.rows, 200)
                val limit = minOf(s.rows, 25)
                for (r in 0 until limit) {
                    for (c in 0 until minOf(s.columns, 20)) {
                        val v = s.getCell(c, r)?.contents?.trim() ?: continue
                        when (v) {
                            "课程编号", "课程名称", "学分" -> score += 40
                            "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日" -> score += 30
                        }
                        if (v.contains("学年学期")) score += 20
                    }
                }
                return score
            }

            val bestIndex = candidates.indices.maxByOrNull { scoreSheet(it) } ?: 0
            val sheet = candidates[bestIndex]

            val data = ArrayList<List<String>>(sheet.rows)
            for (r in 0 until sheet.rows) {
                val line = ArrayList<String>(sheet.columns)
                for (c in 0 until sheet.columns) {
                    val cell = sheet.getCell(c, r)
                    val text = when {
                        cell == null -> ""
                        cell is NumberCell -> BigDecimal.valueOf(cell.value).stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }
                        else -> cell.contents ?: ""
                    }
                    line.add(text)
                }
                data.add(line)
            }
            val merges = sheet.mergedCells.map { range ->
                val tl = range.topLeft
                val br = range.bottomRight
                CellSpan(startRow = tl.row, endRow = br.row, startCol = tl.column, endCol = br.column)
            }
            return TableGrid(data, merges)
        } catch (e: TableFormatException) {
            throw e
        } catch (e: Exception) {
            throw TableFormatException("读取 .xls 工作表失败：${e.message}", e)
        } finally {
            workbook.close()
        }
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) if (bytes[i] != prefix[i]) return false
        return true
    }
}
