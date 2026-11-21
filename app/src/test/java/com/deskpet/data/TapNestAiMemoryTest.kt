package com.deskpet.data

import androidx.test.core.app.ApplicationProvider
import android.content.Context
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

    @Test fun eventsAndPetBubblesShareHistoryWithoutBeingMislabelled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "aitest_" + UUID.randomUUID().toString().replace("-", "")
        try {
            store.appendTurn(id, "user", "你好")
            store.appendTurn(id, "assistant", "你好呀")
            store.appendTurn(id, "user", "连续戳动三次", origin = "event")
            store.appendTurn(id, "assistant", "别戳了啦", origin = "bubble")
            val turns = store.getMemory(id).turns
            assertEquals(listOf("chat", "chat", "event", "bubble"), turns.map { it.origin })
            val model = TapNestAiPrompt.history(TapNestAiSettings(), turns)
            assertTrue(model[2].second.contains("并非用户亲口说的话"))
            assertTrue(model[3].second.contains("桌宠曾经说过的固定台词"))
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
