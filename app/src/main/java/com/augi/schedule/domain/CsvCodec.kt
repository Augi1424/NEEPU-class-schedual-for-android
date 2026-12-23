package com.augi.schedule.domain

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object CsvCodec {
    /** 解析 RFC 4180 CSV，支持引号内换行、"" 转义、CRLF 以及 UTF-8/GB18030/UTF-16 编码。 */
    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, charset("GB18030"))
        }
    }

    fun detectDelimiter(text: String): Char {
        val clean = text.removePrefix("\uFEFF")
        var i = 0
        var inQuotes = false
        var commas = 0
        var tabs = 0
        var semis = 0
        var linesChecked = 0
        var currentCounts = intArrayOf(0, 0, 0)
        while (i < clean.length && linesChecked < 6) {
            val ch = clean[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < clean.length && clean[i + 1] == '"') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (!inQuotes) {
                when (ch) {
                    ',' -> currentCounts[0]++
                    '\t' -> currentCounts[1]++
                    ';' -> currentCounts[2]++
                    '\r', '\n' -> {
                        if (currentCounts.max() > 0) linesChecked++
                        if (linesChecked == 1) {
                            commas = currentCounts[0]; tabs = currentCounts[1]; semis = currentCounts[2]
                        }
                        currentCounts = intArrayOf(0, 0, 0)
                    }
                }
            }
            i++
        }
        val candidates = listOf(',' to commas, '\t' to tabs, ';' to semis)
        val best = candidates.maxByOrNull { it.second } ?: (',' to 0)
        return if (best.second > 0) best.first else ','
    }

    fun parse(text: String, delimiter: Char? = null): List<List<String>> {
        val s = text.removePrefix("\uFEFF")
        if (s.isBlank()) return emptyList()
        val delim = delimiter ?: detectDelimiter(s)
        val out = ArrayList<List<String>>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        var rowTouched = false

        fun finishRow() {
            row.add(field.toString())
            field.setLength(0)
            if (rowTouched || row.any { it.isNotBlank() }) out.add(row.toList())
            row.clear()
            rowTouched = false
        }

        while (i < s.length) {
            val ch = s[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < s.length && s[i + 1] == '"') {
                            field.append('"')
                            i += 2
                            continue
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> {
                    if (field.isEmpty()) {
                        inQuotes = true
                        rowTouched = true
                    } else {
                        field.append(ch)
                    }
                }
                ch == delim -> {
                    row.add(field.toString())
                    field.setLength(0)
                    rowTouched = true
                }
                ch == '\r' -> {
                    if (i + 1 < s.length && s[i + 1] == '\n') i++
                    finishRow()
                }
                ch == '\n' -> finishRow()
                else -> {
                    field.append(ch)
                    if (!ch.isWhitespace()) rowTouched = true
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty() || rowTouched) finishRow()
        return out
    }

    fun escapeField(value: String, delimiter: Char = ','): String {
        return if (value.any { it == delimiter || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value
    }

    fun formatRow(fields: List<String>, delimiter: Char = ','): String =
        fields.joinToString(delimiter.toString()) { escapeField(it, delimiter) }
}
