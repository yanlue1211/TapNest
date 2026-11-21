package com.deskpet.data

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TapNestAiBubbleFormatTest {
    @Test fun structuredJsonBecomesOrderedBubblesAndReadableHistory() {
        val result = TapNestAiBubbleFormat.parse(
            """{"messages":["听见啦！","给我看看。","今天怎么那么开心呀？"]}"""
        )
        assertEquals(listOf("听见啦！", "给我看看。", "今天怎么那么开心呀？"), result.bubbles)
        assertEquals("听见啦！\n给我看看。\n今天怎么那么开心呀？", result.historyText)
        assertFalse(result.historyText.contains("messages"))
    }

    @Test fun validOneMessageHasNoExtraBubbleAndFormattingIsNotShown() {
        val result = TapNestAiBubbleFormat.parse(
            "```json\n{\"messages\":[\"在呢，怎么啦？\"]}\n```"
        )
        assertEquals(listOf("在呢，怎么啦？"), result.bubbles)
        assertEquals("在呢，怎么啦？", result.historyText)
    }

    @Test fun malformedJsonIsPreservedButNeverShownAsRawTransport() {
        val raw = """{"messages":["第一句","第二句" """
        val result = TapNestAiBubbleFormat.parse(raw)
        assertEquals(raw.trim(), result.historyText)
        assertEquals(1, result.bubbles.size)
        assertFalse(result.bubbles[0].contains("messages"))
        assertFalse(result.bubbles[0].contains("{"))
    }

    @Test fun overlyLongOrPlainProviderResponseIsSplitWithoutSilentLoss() {
        val text = "这句话是测试多气泡格式，模型忽然没有遵守长度要求。".repeat(6)
        val result = TapNestAiBubbleFormat.parse(text)
        assertEquals(text, result.historyText)
        assertTrue(result.bubbles.size > 1)
        assertTrue(result.bubbles.all { it.length <= 60 })
        assertEquals(text, result.bubbles.joinToString("").replace(" ", ""))
    }

    @Test fun accidentalProviderPreambleStillYieldsCleanOrderedMessages() {
        val reply = TapNestAiBubbleFormat.parse(
            "好的，以下是输出：\\n```json\\n{\"messages\":[\"先看看这个。\",\"还有一件事！\"]}\\n```".replace("\\\\n", "\\n")
        )
        assertEquals(listOf("先看看这个。", "还有一件事！"), reply.bubbles)
        assertEquals("先看看这个。\n还有一件事！", reply.historyText)
    }

    @Test fun longStructuredReplyIsBoundedAndStoredInFull() {
        val messages = (1..25).map { "第${it}条消息，请继续说话。" }
        val raw = org.json.JSONObject()
            .put("messages", org.json.JSONArray(messages)).toString()
        val reply = TapNestAiBubbleFormat.parse(raw)
        assertEquals(messages.joinToString("\n"), reply.historyText)
        assertEquals(12, reply.bubbles.size)
        assertTrue(reply.bubbles.last().contains("完整回复"))
    }

    @Test fun speechGapIsOneSecondOnlyBetweenDistinctAiBubbles() {
        assertEquals(1000L, TapNestSpeechTiming.BETWEEN_AI_MESSAGES_MS)
        assertTrue(TapNestSpeechTiming.dwellMs("晚安。") > TapNestSpeechTiming.BETWEEN_AI_MESSAGES_MS)
        assertTrue(TapNestSpeechTiming.dwellMs("写长点".repeat(20)) <= 5600L)
    }
}
