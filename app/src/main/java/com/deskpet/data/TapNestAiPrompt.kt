package com.deskpet.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The ordinary app has no dependency on SullyOS prompts, accounts or services. */
val DEFAULT_PET_SYSTEM_PROMPT: String = """
你现在以手机桌面上的小桌宠形态，和用户聊天。
说话自然、口语化，按照 Char 的性格来；不要写成报告、旁白或者朗诵稿。
戳动和主动搭话以自然短句为主；如果真的想连说几句，可以分成几条短消息，不要堆成长篇。日常聊天正常交流，不强行缩短所有回复。
戳动、喂食、洗澡、玩耍是用户触发的互动，不代表你能看到屏幕或现实环境。
不知道的情况就不要编造；可以感知聊天氛围，但别把猜测当成用户的真实想法。
角色有自己的性格、关系和日常，不要替用户虚构经历。
""".trimIndent()

internal object TapNestAiPrompt {
    private fun time(millis: Long, zone: TimeZone): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            .apply { timeZone = zone }.format(Date(millis))

    fun build(
        settings: TapNestAiSettings,
        notes: List<TapNestMemory>,
        latestInput: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault()
    ): String {
        var chars = 0
        val bookText = settings.worldBooks.asSequence()
            .filter { it.enabled && it.content.isNotBlank() }
            .filter { book ->
                !book.keywordOnly || book.keywords
                    .split(',', '，', '、', '\n', ';', '；')
                    .map { it.trim() }.filter { it.isNotEmpty() }
                    .any { latestInput.contains(it, ignoreCase = true) }
            }.take(40).mapNotNull { book ->
                val free = (14_000 - chars).coerceAtLeast(0)
                if (free == 0) null else {
                    val text = book.content.take(free)
                    chars += text.length
                    "【" + book.title.ifBlank { "未命名" }.take(80) + "】\n" + text
                }
            }.joinToString("\n\n")
        val memoryText = notes.joinToString("\n") {
            "- [" + time(it.atMillis, zone).take(10) + "] " + it.text
        }.ifBlank { "暂无长期记忆" }
        val charText = settings.charProfile.ifBlank { settings.personality }
        return buildList {
            add(settings.systemPrompt.ifBlank { DEFAULT_PET_SYSTEM_PROMPT }.take(6000))
            if (charText.isNotBlank()) add("【Char 简单人设】\n" + charText.take(6000))
            if (settings.userProfile.isNotBlank()) add("【User 简单人设】\n" + settings.userProfile.take(6000))
            if (settings.worldSetting.isNotBlank()) add("【基础世界设定】\n" + settings.worldSetting.take(8000))
            if (bookText.isNotBlank()) add("【本轮启用的世界书】\n" + bookText)
            if (settings.timeAwareness) {
                add("【时间感知】\n手机本地时间：" + time(nowMillis, zone) +
                    "（" + zone.id + "）。区分过去、现在、未来；历史事件即使再次被读到也不能当成刚发生。" +
                    "无事实依据时不要虚构角色此刻做了什么。")
            }
            add("【记忆（最近 " + settings.memory.latestMemories +
                " 条 + 语义召回最多 " + settings.memory.vectorRecall + " 条，去重）】\n" + memoryText)
        }.joinToString("\n\n")
    }

    fun history(
        settings: TapNestAiSettings,
        turns: List<TapNestChatTurn>,
        zone: TimeZone = TimeZone.getDefault()
    ): List<Pair<String, String>> = turns.map { turn ->
        val content = when (turn.origin) {
            "event" -> "【桌宠交互或主动发言事件，并非用户亲口说的话】" + turn.content
            "bubble" -> "【桌宠曾经说过的固定台词】" + turn.content
            "reminder" -> "【用户设定的提醒】" + turn.content
            else -> turn.content
        }
        turn.role to if (settings.showHistoryTimestamps) {
            "[" + time(turn.atMillis, zone) + "] " + content
        } else content
    }
}
