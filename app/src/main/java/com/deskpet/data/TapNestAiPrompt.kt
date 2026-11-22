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
        zone: TimeZone = TimeZone.getDefault(),
        charName: String = "角色",
        userName: String = settings.userDisplayName.ifBlank { "你" }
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
            "- " + TapNestMemoryTimeline.renderRecall(it, zone)
        }.ifBlank { "暂无长期记忆" }
        val charText = settings.charProfile.ifBlank { settings.personality }
        return buildList {
            val system = settings.systemPrompt.ifBlank { DEFAULT_PET_SYSTEM_PROMPT }
            // Keep user-authored prompts intact. Adapt only our own bundled
            // default wording to the actual two participants.
            add((if (system == DEFAULT_PET_SYSTEM_PROMPT)
                system.replace("用户", userName)
            else system).take(6000))
            add("【对话双方的实际姓名】\n你是" + charName + "，对方是" + userName +
                "。下文聊天和记忆都属于你们两人；请用自己的第一人称自然叙述。")
            if (charText.isNotBlank()) add("【" + charName + "的人设】\n" + charText.take(6000))
            if (settings.userProfile.isNotBlank()) add("【" + userName + "的人设】\n" + settings.userProfile.take(6000))
            if (settings.worldSetting.isNotBlank()) add("【基础世界设定】\n" + settings.worldSetting.take(8000))
            if (bookText.isNotBlank()) add("【本轮启用的世界书】\n" + bookText)
            if (settings.timeAwareness) {
                add("【时间感知】\n手机本地时间：" + time(nowMillis, zone) +
                    "（" + zone.id + "）。区分过去、现在、未来；历史事件即使再次被读到也不能当成刚发生。" +
                    "无事实依据时不要虚构角色此刻做了什么。")
            }
            add("【长期记忆（最近 " + settings.memory.latestMemories +
                " 条 + 语义召回最多 " + settings.memory.vectorRecall + " 条，去重）】\n" +
                "每条附带其原对话时间及记忆整理时间（" + zone.id + "），均为过去记录。" +
                "不要因本轮再次召回便当成现在刚发生；若记忆叙述了过去或未来计划，" +
                "需结合记录中的时间判断是否已经发生，未知则不要凭空确定。\n" + memoryText)
        }.joinToString("\n\n")
    }

    fun history(
        settings: TapNestAiSettings,
        turns: List<TapNestChatTurn>,
        zone: TimeZone = TimeZone.getDefault(),
        charName: String = "角色",
        userName: String = settings.userDisplayName.ifBlank { "你" }
    ): List<Pair<String, String>> = TapNestConversationPolicy.modelContext(turns).map { turn ->
        val speaker = if (turn.role == "assistant") charName else userName
        val content = when (turn.origin) {
            "event" -> "【互动记录，不是" + userName + "亲口说的话】" +
                turn.content.replace("用户", userName)
            else -> turn.content
        }
        // OpenAI-compatible role identifiers remain machine-readable,
        // but the actual conversation has human names in the text body.
        turn.role to (if (settings.showHistoryTimestamps) {
            "[" + time(turn.atMillis, zone) + "] "
        } else "") + "【" + speaker + "】" + content
    }
}
