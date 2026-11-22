package com.deskpet.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Single timezone-aware renderer for memory cards, recall and summarization.
 * An old memory's creation timestamp must NEVER be mistaken for the original
 * event's time; new memories retain the source conversation span explicitly.
 */
internal object TapNestMemoryTimeline {
    fun time(atMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).apply {
            timeZone = zone
        }.format(Date(atMillis))

    fun renderRecall(memory: TapNestMemory, zone: TimeZone = TimeZone.getDefault()): String {
        val created = "记忆整理/记录时间：" + time(memory.atMillis, zone)
        val start = memory.sourceStartMillis
        val end = memory.sourceEndMillis
        val occurred = if (start != null && end != null && start <= end) {
            if (start == end) "原对话时间：" + time(start, zone)
            else "原对话时间：" + time(start, zone) + " 至 " + time(end, zone)
        } else "原对话时间：旧记忆未单独记录"
        return "［" + occurred + "；" + created + "；时区：" + zone.id + "］" + memory.text
    }

    fun formatSummaryInput(
        turns: List<TapNestChatTurn>,
        characterName: String,
        personName: String,
        zone: TimeZone = TimeZone.getDefault()
    ): String = turns.joinToString("\n") { turn ->
        val speaker = if (turn.origin == "event") "互动事件"
            else if (turn.role == "assistant") characterName else personName
        val content = if (turn.origin == "event") turn.content.replace("用户", personName)
            else turn.content
        "[" + time(turn.atMillis, zone) + " " + zone.id + "] " +
            speaker + "：" + content
    }
}
