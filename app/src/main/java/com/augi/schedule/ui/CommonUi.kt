package com.augi.schedule.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.augi.schedule.data.db.CourseSlotEntity
import com.augi.schedule.data.db.SectionTimeEntity
import com.augi.schedule.domain.ScheduleLogic
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val CoursePalette = listOf(
    Pair(Color(0xFFE3F2FD), Color(0xFF0D47A1)),
    Pair(Color(0xFFE8F5E9), Color(0xFF1B5E20)),
    Pair(Color(0xFFFFF3E0), Color(0xFFE65100)),
    Pair(Color(0xFFF3E5F5), Color(0xFF4A148C)),
    Pair(Color(0xFFE0F7FA), Color(0xFF006064)),
    Pair(Color(0xFFFFEBEE), Color(0xFFB71C1C)),
    Pair(Color(0xFFF1F8E9), Color(0xFF33691E)),
    Pair(Color(0xFFEDE7F6), Color(0xFF311B92)),
    Pair(Color(0xFFFFF8E1), Color(0xFF6D4C41)),
    Pair(Color(0xFFE0F2F1), Color(0xFF004D40))
)

fun courseColors(index: Int): Pair<Color, Color> =
    CoursePalette[Math.floorMod(index, CoursePalette.size)]

fun formatEpochDay(epochDay: Long?): String =
    if (epochDay == null) "" else LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))

fun formatShortDate(date: LocalDate): String = "${date.monthValue}/${date.dayOfMonth}"

fun parseFlexibleDate(text: String): LocalDate? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val patterns = listOf("yyyy-M-d", "yyyy/M/d", "yyyy.M.d")
    for (p in patterns) {
        try {
            return LocalDate.parse(t, DateTimeFormatter.ofPattern(p, Locale.US))
        } catch (_: Exception) {
        }
    }
    return null
}

fun alignMonday(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

fun showDatePicker(context: Context, initial: LocalDate, onPicked: (LocalDate) -> Unit) {
    DatePickerDialog(
        context,
        { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d)) },
        initial.year,
        initial.monthValue - 1,
        initial.dayOfMonth
    ).show()
}

fun showTimePicker(context: Context, initialMinute: Int, onPicked: (Int) -> Unit) {
    TimePickerDialog(
        context,
        { _, h, m -> onPicked(h * 60 + m) },
        initialMinute / 60,
        initialMinute % 60,
        true
    ).show()
}

@Composable
fun SimpleDropdown(
    selectedLabel: String,
    options: List<Pair<Long, String>>,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { expanded = true }) {
            Text(selectedLabel, maxLines = 1)
            androidx.compose.material3.Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

fun slotTimeText(slot: CourseSlotEntity, sectionTimes: List<SectionTimeEntity>): String {
    val times = sectionTimes.associateBy { it.sectionNo }
    val start = times[slot.startSection]?.startMinute
    val end = times[slot.endSection]?.endMinute
    return if (start != null && end != null) {
        " · ${ScheduleLogic.formatMinutes(start)}-${ScheduleLogic.formatMinutes(end)}"
    } else ""
}
