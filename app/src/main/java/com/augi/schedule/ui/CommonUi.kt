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
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import com.augi.schedule.domain.ReminderLogic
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

/**
 * 返回一个函数：调用时若 Android 13+ 未授予通知权限则弹出系统授权框，否则直接回调 true。
 * 用于开始番茄钟或开启日程/待办/小节提醒时顺手引导授权。
 */
@Composable
fun rememberNotificationPermissionRequester(onResult: (Boolean) -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult(granted)
    }
    return {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) onResult(true) else launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onResult(true)
        }
    }
}

/**
 * 通用「提前通知时间」选择器：预设下拉 + 自定义分钟输入。
 * value 为 null 表示不提醒，0 表示准时，正整数表示提前 N 分钟。
 */
@Composable
fun RemindBeforeSelector(
    value: Int?,
    onChange: (Int?) -> Unit,
    enabled: Boolean = true,
    disabledHint: String? = null,
    label: String = "系统通知提前时间"
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        if (!enabled) {
            Text(
                disabledHint ?: "开启后可选择提醒提前时间",
                fontSize = 12.sp,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        val opts = ReminderLogic.PRESET_OPTIONS.map { (min, text) -> ReminderLogic.advanceToOptionId(min) to text } +
            (-2L to "自定义提前分钟数…")
        val normalizedValue = value?.let { if (it < 0) null else it }
        val isCustomValue = normalizedValue != null && ReminderLogic.PRESET_OPTIONS.none { it.first == normalizedValue }
        var customEditing by remember { mutableStateOf(false) }
        var customText by remember { mutableStateOf(if (isCustomValue) normalizedValue.toString() else "10") }

        // 编辑已有条目（value 本身不在预设内）时，自动进入自定义输入展开态
        LaunchedEffect(isCustomValue) {
            if (isCustomValue) customText = normalizedValue.toString()
        }

        val selectedId = when {
            customEditing -> -2L
            normalizedValue == null -> -1L
            isCustomValue -> -2L
            else -> normalizedValue.toLong()
        }
        val selectedLabel = opts.firstOrNull { it.first == selectedId }?.second ?: "不提醒"
        SimpleDropdown(
            selectedLabel = selectedLabel,
            options = opts,
            onSelect = { chosenId ->
                when (chosenId) {
                    -1L -> { customEditing = false; onChange(null) }
                    -2L -> {
                        customEditing = true
                        val cur = customText.toIntOrNull()?.takeIf { it in 1..ReminderLogic.MAX_EVENT_ADVANCE_MIN } ?: (normalizedValue ?: 10)
                        customText = cur.toString()
                        onChange(cur)
                    }
                    else -> { customEditing = false; onChange(ReminderLogic.optionIdToAdvance(chosenId)) }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (selectedId == -2L) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { input ->
                        customText = input.filter { it.isDigit() }.take(5)
                        val n = customText.toIntOrNull()
                        onChange(if (n != null && n in 1..ReminderLogic.MAX_EVENT_ADVANCE_MIN) n else null)
                    },
                    label = { Text("提前分钟数（1～10080）", fontSize = 11.sp) },
                    isError = customText.toIntOrNull()?.let { it !in 1..ReminderLogic.MAX_EVENT_ADVANCE_MIN } ?: true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            if (value == null && selectedId == -2L) "当前未生效：请输入 1～10080 的整数分钟，或重新选择预设项"
            else "当前：${ReminderLogic.remindLabel(value)}（纯本地系统通知，不联网）",
            fontSize = 11.sp,
            color = if (value == null && selectedId == -2L) androidx.compose.material3.MaterialTheme.colorScheme.error
                    else androidx.compose.material3.MaterialTheme.colorScheme.primary
        )
    }
}
