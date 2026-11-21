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
        assertTrue(text.contains("【Char 简单人设】\n旧人设"))
        assertTrue(text.contains("【User 简单人设】\n用户喜欢玩具"))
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

    @Test fun timeAndTimestampSwitchesIndependent() {
        val turn = TapNestChatTurn(1L, "user", "早安", 0L)
        val s = TapNestAiSettings(timeAwareness = true, showHistoryTimestamps = true)
        assertTrue(TapNestAiPrompt.build(s, emptyList(), "嗨", 0L, zone).contains("1970-01-01 08:00:00"))
        assertTrue(TapNestAiPrompt.history(s, listOf(turn), zone)[0].second.startsWith("[1970-01-01 08:00:00]"))
        val off = s.copy(timeAwareness = false, showHistoryTimestamps = false)
        assertFalse(TapNestAiPrompt.build(off, emptyList(), "嗨", 0L, zone).contains("1970-01-01"))
        assertEquals("早安", TapNestAiPrompt.history(off, listOf(turn), zone)[0].second)
    }
}
