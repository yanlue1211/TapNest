package com.deskpet.data

import org.junit.Assert.*
import org.junit.Test

class TapNestConversationPolicyTest {
    private fun turn(sequence: Long, role: String, text: String, origin: String) =
        TapNestChatTurn(sequence, role, text, sequence * 1000L, origin)

    @Test fun oldAndNewFixedLinesRemainVisibleButNeverEnterAiOrMemory() {
        val turns = listOf(
            turn(1L, "user", "早上好", "chat"),
            turn(2L, "assistant", "我在这里～", "bubble"), // Legacy data.
            turn(3L, "assistant", "早安呀", "chat"),
            turn(4L, "assistant", "戳到我啦", "bubble"),
            turn(5L, "user", "用户戳了三下", "event")
        )
        assertEquals(5, turns.size)
        assertEquals(listOf(1L, 3L, 5L),
            TapNestConversationPolicy.modelContext(turns).map { it.sequence })
        val state = TapNestMemoryState(turns = turns)
        assertEquals(listOf(1L, 3L, 5L),
            TapNestConversationPolicy.unsummarized(state).map { it.sequence })
    }

    @Test fun manyFixedLinesDoNotTriggerSummarizationOrDisplaceRecentContext() {
        val turns = listOf(turn(1L, "user", "我爱热可可", "chat")) +
            (2L..80L).map { turn(it, "assistant", "预设台词$it", "bubble") } +
            listOf(turn(81L, "assistant", "我记得！", "chat"))
        val state = TapNestMemoryState(turns = turns, lastSummarizedSequence = 0L)
        assertEquals(2, TapNestConversationPolicy.unsummarized(state).size)
        assertEquals(listOf("我爱热可可", "我记得！"),
            TapNestConversationPolicy.modelContext(turns).takeLast(30).map { it.content })
        assertEquals(81L, TapNestConversationPolicy.lastRealSequence(state))
    }

    @Test fun manualBoundaryExcludesOnlyPresetTailAndNeverResummarizesOldMessages() {
        val turns = listOf(
            turn(10L, "assistant", "已总结过", "chat"),
            turn(11L, "assistant", "预设一", "bubble"),
            turn(12L, "user", "新的真实对话", "chat"),
            turn(13L, "assistant", "预设二", "bubble"),
            turn(14L, "assistant", "预设三", "bubble")
        )
        val state = TapNestMemoryState(
            lastSummarizedSequence = 10L, turns = turns
        )
        assertEquals(12L, TapNestConversationPolicy.lastRealSequence(state))
        assertEquals(listOf(12L), TapNestConversationPolicy.unsummarized(state).map { it.sequence })
        assertEquals(listOf(12L),
            TapNestConversationPolicy.unsummarized(state, 12L).map { it.sequence })
        assertTrue(TapNestConversationPolicy.unsummarized(state, 11L).isEmpty())
    }

    @Test fun autoSummaryCountsEachGeneratedBubbleButNoPresetsOrEvents() {
        val turns = listOf(
            turn(1L, "user", "普通问题", "chat"),
            turn(2L, "assistant", "预设一句", "bubble"),
            turn(3L, "assistant", "固定提醒", "reminder"),
            turn(4L, "user", "用户连续戳了你3下", "event"),
            TapNestChatTurn(5L, "assistant", "第一句话", 6000L, replyId = "replyA"),
            TapNestChatTurn(6L, "assistant", "第二句话", 6000L, replyId = "replyA"),
            turn(7L, "user", "后来又问", "chat"),
            TapNestChatTurn(8L, "assistant", "下一轮回复", 9000L, replyId = "replyB"),
            turn(9L, "user", "现在可以自然地和用户主动说一句话。", "event")
        )
        assertEquals(3, TapNestConversationPolicy.countGeneratedMessages(turns))
        assertEquals(listOf(1L, 4L, 5L, 6L, 7L, 8L),
            TapNestConversationPolicy.modelContext(turns).map { it.sequence })
        val state = TapNestMemoryState(turns = turns)
        assertEquals(3, TapNestConversationPolicy.countGeneratedMessages(
            TapNestConversationPolicy.unsummarized(state)))
    }

    @Test fun legacySameTimestampAiBubblesAreStillSeparateMessages() {
        val turns = listOf(
            TapNestChatTurn(1L, "assistant", "一", 1000L),
            TapNestChatTurn(2L, "assistant", "二", 1000L),
            TapNestChatTurn(3L, "assistant", "三", 1500L)
        )
        assertEquals(3, TapNestConversationPolicy.countGeneratedMessages(turns))
    }

    @Test fun eightyFixedPhrasesDoNotConsumeTheTwentyRealMessageQuota() {
        val turns = (1L..80L).map { turn(it, "assistant", "戳动预设", "bubble") } +
            (81L..94L).map { turn(it, "assistant", "角色真正说的话", "chat") } +
            (95L..120L).map { turn(it, "assistant", "定时提醒文案", "reminder") }
        assertEquals(14, TapNestConversationPolicy.countGeneratedMessages(
            TapNestConversationPolicy.modelContext(turns)))
        val twenty = turns +
            (121L..126L).map { turn(it, "assistant", "角色自己生成的第${it}条", "chat") }
        assertEquals(20, TapNestConversationPolicy.countGeneratedMessages(
            TapNestConversationPolicy.unsummarized(TapNestMemoryState(turns = twenty))))
    }

    @Test fun presetOnlyHistoryRequiresNoPaidSummary() {
        val state = TapNestMemoryState(turns = (1L..40L).map {
            turn(it, "assistant", "预设$it", "bubble")
        })
        assertTrue(TapNestConversationPolicy.unsummarized(state).isEmpty())
        assertEquals(0L, TapNestConversationPolicy.lastRealSequence(state))
    }
}
