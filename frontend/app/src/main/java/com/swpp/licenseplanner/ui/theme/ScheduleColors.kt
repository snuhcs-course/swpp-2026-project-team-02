package com.swpp.licenseplanner.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

internal enum class ScheduleColor(val label: String, val defaultArgb: Long) {
    Done("다 했어요", 0xFF48A66C), Partly("일부 했어요", 0xFFF2CE55),
    Missed("못 했어요", 0xFFD85A61), Unknown("미확인·앞으로의 일정", 0xFF55585F),
    Phone("기존 캘린더 일정", 0xFFE2E2E5), Exam("시험일", 0xFFB52E3C), Conflict("충돌 느낌표", 0xFFD7373F);
    val defaultColor: Color get() = Color(defaultArgb)
}

/** Observable display preferences; plan contents and completion records never change with a color. */
internal object ScheduleColors {
    var overrides by mutableStateOf<Map<ScheduleColor, Long>>(emptyMap())
        private set
    fun color(key: ScheduleColor): Color = Color(overrides[key] ?: key.defaultArgb)
    fun replace(colors: Map<ScheduleColor, Long>) { overrides = colors.filter { (key, value) -> value != key.defaultArgb } }
    fun load(context: Context) {
        val saved = context.applicationContext.getSharedPreferences("schedule-colors", Context.MODE_PRIVATE)
        overrides = ScheduleColor.entries.mapNotNull { key ->
            if (!saved.contains(key.name)) null else runCatching { saved.getLong(key.name, key.defaultArgb) }.getOrNull()
                ?.takeIf { it in 0xFF000000L..0xFFFFFFFFL }?.let { key to it }
        }.toMap().filter { (key, value) -> value != key.defaultArgb }
    }
    fun save(context: Context, key: ScheduleColor, argb: Long) {
        if (argb !in 0xFF000000L..0xFFFFFFFFL) return
        if (argb == key.defaultArgb) {
            context.applicationContext.getSharedPreferences("schedule-colors", Context.MODE_PRIVATE).edit().remove(key.name).apply()
            overrides = overrides - key
            return
        }
        context.applicationContext.getSharedPreferences("schedule-colors", Context.MODE_PRIVATE).edit().putLong(key.name, argb).apply()
        overrides = overrides + (key to argb)
    }
    fun reset(context: Context) {
        context.applicationContext.getSharedPreferences("schedule-colors", Context.MODE_PRIVATE).edit().clear().apply()
        overrides = emptyMap()
    }
}

internal fun parseScheduleColor(text: String): Long? = text.trim().removePrefix("#")
    .takeIf { it.length == 6 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }
    ?.toLongOrNull(16)?.or(0xFF000000L)
