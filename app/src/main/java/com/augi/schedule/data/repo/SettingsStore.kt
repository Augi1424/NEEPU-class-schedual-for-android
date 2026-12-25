package com.augi.schedule.data.repo

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kebiao_settings", Context.MODE_PRIVATE)

    private val _currentSemesterId = MutableStateFlow(prefs.getLong(KEY_SEMESTER, 0L))
    val currentSemesterId: StateFlow<Long> = _currentSemesterId.asStateFlow()

    private val _showCreditsOnCard = MutableStateFlow(prefs.getBoolean(KEY_SHOW_CREDIT, true))
    val showCreditsOnCard: StateFlow<Boolean> = _showCreditsOnCard.asStateFlow()

    private val _showWeekend = MutableStateFlow(prefs.getBoolean(KEY_SHOW_WEEKEND, true))
    val showWeekend: StateFlow<Boolean> = _showWeekend.asStateFlow()

    private val _defaultCohortYear = MutableStateFlow(prefs.getInt(KEY_COHORT_YEAR, 2025))
    val defaultCohortYear: StateFlow<Int> = _defaultCohortYear.asStateFlow()

    /** SYSTEM（跟随系统）/ LIGHT（亮色）/ DARK（暗色），默认跟随系统。 */
    private val _themeMode = MutableStateFlow(normalizeThemeMode(prefs.getString(KEY_THEME_MODE, "SYSTEM")))
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    /** GPA 计算时，未填绩点的已选课程是否按 0 绩点计入分母；默认关闭（未填不纳入统计）。 */
    private val _gpaCountUnfilledZero = MutableStateFlow(prefs.getBoolean(KEY_GPA_UNFILLED_ZERO, false))
    val gpaCountUnfilledZero: StateFlow<Boolean> = _gpaCountUnfilledZero.asStateFlow()

    /** 小节上下课提醒：默认两个小节集合均为空 = 默认不提醒；提前分钟数默认 10 分钟（可自定义 0～180）。 */
    private val _sectionRemindStartSections = MutableStateFlow(loadIntSet(KEY_SECTION_REMIND_STARTS))
    val sectionRemindStartSections: StateFlow<Set<Int>> = _sectionRemindStartSections.asStateFlow()

    private val _sectionRemindEndSections = MutableStateFlow(loadIntSet(KEY_SECTION_REMIND_ENDS))
    val sectionRemindEndSections: StateFlow<Set<Int>> = _sectionRemindEndSections.asStateFlow()

    private val _sectionRemindAdvanceMinutes = MutableStateFlow(
        prefs.getInt(KEY_SECTION_REMIND_ADVANCE, 10).coerceIn(0, 180)
    )
    val sectionRemindAdvanceMinutes: StateFlow<Int> = _sectionRemindAdvanceMinutes.asStateFlow()

    private fun loadIntSet(key: String): Set<Int> =
        prefs.getStringSet(key, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.filter { it in 1..30 }.toSet()

    fun setSectionRemindStartSections(sections: Set<Int>) {
        val clean = sections.filter { it in 1..30 }.toSet()
        prefs.edit().putStringSet(KEY_SECTION_REMIND_STARTS, clean.map { it.toString() }.toSet()).apply()
        _sectionRemindStartSections.value = clean
    }

    fun setSectionRemindEndSections(sections: Set<Int>) {
        val clean = sections.filter { it in 1..30 }.toSet()
        prefs.edit().putStringSet(KEY_SECTION_REMIND_ENDS, clean.map { it.toString() }.toSet()).apply()
        _sectionRemindEndSections.value = clean
    }

    fun setSectionRemindAdvanceMinutes(minutes: Int) {
        val clean = minutes.coerceIn(0, 180)
        prefs.edit().putInt(KEY_SECTION_REMIND_ADVANCE, clean).apply()
        _sectionRemindAdvanceMinutes.value = clean
    }

    fun setCurrentSemesterId(id: Long) {
        prefs.edit().putLong(KEY_SEMESTER, id).apply()
        _currentSemesterId.value = id
    }

    fun setShowCreditsOnCard(v: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_CREDIT, v).apply()
        _showCreditsOnCard.value = v
    }

    fun setShowWeekend(v: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_WEEKEND, v).apply()
        _showWeekend.value = v
    }

    fun setDefaultCohortYear(year: Int) {
        prefs.edit().putInt(KEY_COHORT_YEAR, year).apply()
        _defaultCohortYear.value = year
    }

    fun setThemeMode(mode: String) {
        val clean = normalizeThemeMode(mode)
        prefs.edit().putString(KEY_THEME_MODE, clean).apply()
        _themeMode.value = clean
    }

    fun setGpaCountUnfilledZero(v: Boolean) {
        prefs.edit().putBoolean(KEY_GPA_UNFILLED_ZERO, v).apply()
        _gpaCountUnfilledZero.value = v
    }

    private fun normalizeThemeMode(raw: String?): String =
        if (raw == "LIGHT" || raw == "DARK") raw else "SYSTEM"

    companion object {
        private const val KEY_SEMESTER = "current_semester_id"
        private const val KEY_SHOW_CREDIT = "show_credit_on_card"
        private const val KEY_SHOW_WEEKEND = "show_weekend"
        private const val KEY_COHORT_YEAR = "default_cohort_year"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_GPA_UNFILLED_ZERO = "gpa_count_unfilled_zero"
        private const val KEY_SECTION_REMIND_STARTS = "section_remind_starts"
        private const val KEY_SECTION_REMIND_ENDS = "section_remind_ends"
        private const val KEY_SECTION_REMIND_ADVANCE = "section_remind_advance_min"
    }
}
