package com.deskpet.data

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class TapNestAiMemoryTest {
    @Test fun newestAndSemanticRecallAreDistinct() {
        val all = (1..18).map {
            TapNestMemory(id = "m$it", text = "记忆 $it", atMillis = it.toLong(),
                vector = listOf(if (it == 2) 1f else 0f, if (it == 2) 0f else 1f))
        }
        val result = TapNestMemoryRecall.select(all, listOf(1f, 0f), 5, 10)
        assertEquals(15, result.size)
        assertEquals(listOf("m18", "m17", "m16", "m15", "m14"), result.take(5).map { it.id })
        assertTrue(result.drop(5).any { it.id == "m2" })
        assertEquals(result.size, result.distinctBy { it.id }.size)
    }

    @Test fun missingEmbeddingNeverInventsSemanticMemories() {
        val notes = listOf(TapNestMemory(id = "1", text = "一"), TapNestMemory(id = "2", text = "二"))
        assertEquals(listOf("2"), TapNestMemoryRecall.select(notes, null, 1, 10).map { it.id })
        assertTrue(TapNestMemoryRecall.cosine(listOf(1f), listOf(1f, 2f)).isNaN())
    }

    @Test fun failedSummaryDoesNotPruneRawChatAndSuccessKeepsNewest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "aitest_" + UUID.randomUUID().toString().replace("-", "")
        try {
            val s = TapNestAiSettings(
                memory = AiMemoryOptions(summarizeEvery = 2, keepRecent = 2)
            )
            store.saveSettings(id, s)
            for (i in 1..6) store.appendTurn(id, if (i % 2 == 0) "assistant" else "user", "消息 $i")
            assertEquals(6, store.getMemory(id).turns.size)
            store.completeSummary(id, 4, "聊过的事情")
            val state = store.getMemory(id)
            assertEquals(2, state.turns.size)
            assertEquals(listOf(5L, 6L), state.turns.map { it.sequence })
            assertEquals(1, state.memories.size)
            store.completeSummary(id, 4, "重复调用")
            assertEquals(1, store.getMemory(id).memories.size)
            assertEquals(4L, store.getMemory(id).lastSummarizedSequence)
        } finally {
            store.delete(id)
        }
    }

    @Test fun eventsRemainVisibleToModelButPresetBubblesStayLocalOnly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "aitest_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.appendTurn(id, "user", "你好")
            store.appendTurn(id, "assistant", "你好呀")
            store.appendTurn(id, "user", "连续戳动三次", origin = "event")
            store.appendTurn(id, "assistant", "别戳了啦", origin = "bubble")
            val turns = store.getMemory(id).turns
            // Physical activity history still shows the user's fixed speech.
            assertEquals(listOf("chat", "chat", "event", "bubble"), turns.map { it.origin })
            val model = TapNestAiPrompt.history(TapNestAiSettings(), turns)
            assertEquals(3, model.size)
            assertEquals(listOf("user", "assistant", "user"), model.map { it.first })
            assertTrue(model[2].second.contains("互动记录，不是你亲口说的话"))
            assertTrue(model.none { it.second.contains("别戳了啦") })
        } finally { store.delete(id) }
    }

    @Test fun manualSummaryOverrideKeepsSelectedLastXAndUpdatesProgress() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "manual2_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.saveSettings(id, TapNestAiSettings(memory =
                AiMemoryOptions(summarizeEvery = 20, keepRecent = 30)))
            for (i in 1..12) store.appendTurn(id, if (i % 2 == 0) "assistant" else "user", "原话$i")
            store.completeSummary(id, 7L, "第一批长期记忆", keepRecentOverride = 3)
            assertEquals(listOf(8L, 9L, 10L, 11L, 12L),
                store.getMemory(id).turns.map { it.sequence })
            store.completeSummary(id, 12L, "第二批长期记忆", keepRecentOverride = 3)
            assertEquals(listOf(10L, 11L, 12L), store.getMemory(id).turns.map { it.sequence })
            assertEquals(12L, store.getMemory(id).lastSummarizedSequence)
            assertEquals(30, store.getSettings(id).memory.keepRecent) // Override is for one run only.
            store.appendTurn(id, "user", "新消息")
            assertEquals(listOf(13L), store.getMemory(id).turns
                .filter { it.sequence > store.getMemory(id).lastSummarizedSequence }.map { it.sequence })
            store.completeSummary(id, 13L, "第三条记忆", keepRecentOverride = 0)
            assertTrue(store.getMemory(id).turns.isEmpty())
        } finally { store.delete(id) }
    }


    @Test fun oneAiGenerationStoresMultipleMessagesAtomicallyWithoutJsonEnvelope() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "aibubbles_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.appendTurn(id, "user", "来聊天")
            val reply = TapNestAiBubbleFormat.parse(
                """{"messages":["来啦。","今天过得怎么样？","我正准备出门。"]}"""
            )
            store.appendTurns(id, "assistant", reply.messageLines)
            val state = store.getMemory(id)
            assertEquals(listOf(1L, 2L, 3L, 4L), state.turns.map { it.sequence })
            assertEquals(listOf("user", "assistant", "assistant", "assistant"),
                state.turns.map { it.role })
            assertEquals(listOf("来聊天", "来啦。", "今天过得怎么样？", "我正准备出门。"),
                state.turns.map { it.content })
            assertEquals(5L, state.nextSequence)
            assertTrue(state.turns.none { it.content.contains("messages") })
            store.completeSummary(id, 4L, "桌宠介绍了一下自己的计划", keepRecentOverride = 2)
            assertEquals(listOf(3L, 4L), store.getMemory(id).turns.map { it.sequence })
            store.appendTurn(id, "user", "路上小心")
            assertEquals(5L, store.getMemory(id).turns.last().sequence)
        } finally { store.delete(id) }
    }

    @Test fun groupedModelReplyHasOneReplyIdAndMemoryPreservesSourceTime() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(ctx)
        val id = "dated_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.appendTurn(id, "user", "早安")
            store.appendTurns(id, "assistant", listOf("在呢。", "早上吃了什么？", "一起出门吧。"))
            val generated = store.getMemory(id).turns.filter { it.role == "assistant" }
            assertEquals(1, generated.map { it.replyId }.distinct().size)
            assertTrue(generated[0].replyId.isNotBlank())
            assertEquals(3, TapNestConversationPolicy.countGeneratedMessages(generated))
            store.completeSummary(id, 4L, "我和言略聊了早饭。",
                sourceStartMillis = 1000L, sourceEndMillis = 2000L)
            val note = store.getMemory(id).memories.single()
            assertEquals(1000L, note.sourceStartMillis)
            assertEquals(2000L, note.sourceEndMillis)
            assertTrue(note.text.startsWith("我和"))
        } finally { store.delete(id) }
    }

    @Test fun invalidAiBatchCannotPartiallyCommit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "aibubbles_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.appendTurn(id, "user", "第一句")
            val before = store.getMemory(id)
            runCatching { store.appendTurns(id, "assistant", listOf("你好", "  ")) }
                .onSuccess { fail("Blank second bubble must reject the whole batch") }
            assertEquals(before, store.getMemory(id))
        } finally { store.delete(id) }
    }

    @Test fun retainingThirtyRealMessagesNeverCountsPresetSpeechAsRealChat() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(ctx)
        val id = "presetret_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.saveSettings(id, TapNestAiSettings(memory =
                AiMemoryOptions(summarizeEvery = 20, keepRecent = 2)))
            store.appendTurn(id, "user", "真实提问一")
            repeat(25) { store.appendTurn(id, "assistant", "预设第${it}句", origin = "bubble") }
            store.appendTurn(id, "assistant", "真正的模型回答")
            repeat(25) { store.appendTurn(id, "assistant", "后续预设第${it}句", origin = "bubble") }
            val lastSequence = store.getMemory(id).turns.last().sequence
            store.completeSummary(id, lastSequence, "已成功提取真正的对话", keepRecentOverride = 2)
            val recent = store.getMemory(id).turns
            assertEquals(listOf("真实提问一", "真正的模型回答"),
                TapNestConversationPolicy.modelContext(recent).map { it.content })
            assertEquals(2, recent.count { TapNestConversationPolicy.isFixedSpeech(it) })
            assertEquals(1, store.getMemory(id).memories.size)
            store.completeSummary(id, lastSequence, "重复总结")
            assertEquals(1, store.getMemory(id).memories.size)
        } finally { store.delete(id) }
    }

    @Test fun manualSummaryOfOnlyFixedPresetLinesDoesNotCallUnconfiguredApi() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(ctx)
        val id = "presetonly_" + UUID.randomUUID().toString().replace("-", "")
        try {
            // enabled=true but no API configured: a bug that attempts paid
            // summarization would throw instead of returning zero batches.
            store.saveSettings(id, TapNestAiSettings(enabled = true))
            repeat(35) {
                store.appendTurn(id, "assistant", "预设台词：$it", origin = "bubble")
            }
            val result = TapNestAiEngine(store).summarizeAllUnsummarized(id, keepRecent = 30)
            assertEquals(0, result.batches)
            assertEquals(35, store.getMemory(id).turns.size)
            assertTrue(store.getMemory(id).memories.isEmpty())
        } finally { store.delete(id) }
    }

    @Test fun settingsStayPerPetAndSecretsDoNotLeakIntoMemories() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val a = "aitest_" + UUID.randomUUID().toString().replace("-", "")
        val b = "aitest_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.saveSettings(a, TapNestAiSettings(chat = AiEndpoint("https://example.com/v1", "test-secret", "model-a")))
            assertEquals("test-secret", store.getSettings(a).chat.apiKey)
            assertTrue(store.getSettings(b).chat.apiKey.isBlank())
            store.appendTurn(a, "user", "你好")
            assertTrue(store.getMemory(b).turns.isEmpty())
            assertFalse(store.getMemory(a).toString().contains("test-secret"))
        } finally {
            store.delete(a)
            store.delete(b)
        }
    }
}
