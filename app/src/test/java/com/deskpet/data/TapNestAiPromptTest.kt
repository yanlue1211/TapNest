package com.deskpet.data

import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class TapNestAiPromptTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")

    @Test fun identityWorldAndOldCharacterArePreserved() {
        val s = TapNestAiSettings(personality = "旧人设", userProfile = "用户喜欢玩具",
            worldSetting = "住在小镇")
        val text = TapNestAiPrompt.build(s, emptyList(), "你好", 0L, zone)
        assertTrue(text.contains("【角色的人设】\n旧人设"))
        assertTrue(text.contains("【你的人设】\n用户喜欢玩具"))
        assertTrue(text.contains("【基础世界设定】\n住在小镇"))
        assertTrue(text.contains("口语化"))
    }

    @Test fun keywordWorldBookTriggersOnlyOnLatestInput() {
        val s = TapNestAiSettings(worldBooks = listOf(
            AiWorldBookEntry(title = "飞盘", content = "喜欢玩飞盘", keywordOnly = true,
                keywords = "飞盘, frisbee"),
            AiWorldBookEntry(title = "常驻", content = "住在小房间"),
            AiWorldBookEntry(title = "禁用", content = "不要出现", enabled = false)
        ))
        val noHit = TapNestAiPrompt.build(s, emptyList(), "在干嘛", 0L, zone)
        assertFalse(noHit.contains("喜欢玩飞盘"))
        assertTrue(noHit.contains("住在小房间"))
        assertFalse(noHit.contains("不要出现"))
        val hit = TapNestAiPrompt.build(s, emptyList(), "FRISBEE", 0L, zone)
        assertTrue(hit.contains("喜欢玩飞盘"))
    }

    @Test fun fixedPresetAssistantRowsNeverBecomeAiHistory() {
        val settings = TapNestAiSettings(showHistoryTimestamps = false)
        val data = listOf(
            TapNestChatTurn(1L, "user", "早上好", 1000L),
            TapNestChatTurn(2L, "assistant", "我在这里～", 2000L, origin = "bubble"),
            TapNestChatTurn(3L, "user", "用户刚刚戳动", 3000L, origin = "event"),
            TapNestChatTurn(4L, "assistant", "今天要出门啦", 4000L),
            TapNestChatTurn(5L, "assistant", "嘿嘿，戳到我啦", 5000L, origin = "bubble")
        )
        val messages = TapNestAiPrompt.history(settings, data, zone)
        assertEquals(listOf("【你】早上好", "【你】【互动记录，不是你亲口说的话】你刚刚戳动",
            "【角色】今天要出门啦"), messages.map { it.second })
        assertEquals(listOf("user", "user", "assistant"), messages.map { it.first })
    }

    @Test fun realNamesAndRecallDatesReachTheCharacterWithoutGenericRoleLabels() {
        val memory = TapNestMemory(
            id = "one", text = "我和言略约好了周末看电影。",
            atMillis = 86_400_000L, sourceStartMillis = 0L, sourceEndMillis = 3600_000L
        )
        val settings = TapNestAiSettings(userDisplayName = "言略")
        val prompt = TapNestAiPrompt.build(settings, listOf(memory),
            "周末去吗", nowMillis = 172_800_000L, zone = zone,
            charName = "张真源", userName = "言略")
        assertTrue(prompt.contains("你是张真源，对方是言略"))
        assertTrue(prompt.contains("【张真源的人设】").not()) // no profile entered
        assertTrue(prompt.contains("原对话时间：1970-01-01 08:00:00"))
        assertTrue(prompt.contains("记忆整理/记录时间：1970-01-02 08:00:00"))
        assertTrue(prompt.contains("时区：Asia/Shanghai"))
        assertFalse(prompt.contains("助手以"))
        val history = TapNestAiPrompt.history(settings,
            listOf(TapNestChatTurn(1L, "user", "你好", 0L),
                TapNestChatTurn(2L, "assistant", "我在呢。", 1000L)),
            zone, charName = "张真源", userName = "言略")
        assertTrue(history[0].second.contains("【言略】你好"))
        assertTrue(history[1].second.contains("【张真源】我在呢。"))
    }

    @Test fun oldMemoryOnlyContainsRecordingTimeNotInventedEventTime() {
        val old = TapNestMemory(id = "old", text = "我记得我们聊过音乐。",
            atMillis = 0L)
        val recalled = TapNestMemoryTimeline.renderRecall(old, zone)
        assertTrue(recalled.contains("旧记忆未单独记录"))
        assertTrue(recalled.contains("记忆整理/记录时间：1970-01-01"))
        assertFalse(recalled.contains("原对话时间：1970-01-01"))
    }

    @Test fun timeAndTimestampSwitchesIndependent() {
        val turn = TapNestChatTurn(1L, "user", "早安", 0L)
        val s = TapNestAiSettings(timeAwareness = true, showHistoryTimestamps = true)
        assertTrue(TapNestAiPrompt.build(s, emptyList(), "嗨", 0L, zone).contains("1970-01-01 08:00:00"))
        assertTrue(TapNestAiPrompt.history(s, listOf(turn), zone)[0].second.startsWith("[1970-01-01 08:00:00]"))
        val off = s.copy(timeAwareness = false, showHistoryTimestamps = false)
        assertFalse(TapNestAiPrompt.build(off, emptyList(), "嗨", 0L, zone).contains("1970-01-01"))
        assertEquals("【你】早安", TapNestAiPrompt.history(off, listOf(turn), zone)[0].second)
    }
}
