package com.deskpet.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class TapNestAiManualMemoryTest {
    @Test fun addEditDeleteKeepsOtherMemoriesAndClearsOldVector() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TapNestAiStore(context)
        val id = "manual_" + UUID.randomUUID().toString().replace("-", "")
        try {
            val first = store.addMemory(id, "原始记忆")
            store.setMemoryVector(id, first.id, listOf(0.3f, 0.5f), first.text)
            assertEquals(2, store.getMemory(id).memories.first().vector.size)
            store.editMemory(id, first.id, "修改后的记忆")
            store.setMemoryVector(id, first.id, listOf(0.3f, 0.5f), "原始记忆")
            val changed = store.getMemory(id).memories.first()
            assertEquals("修改后的记忆", changed.text)
            assertEquals(first.id, store.getMemory(id).memories.last().id)
            assertTrue(changed.vector.isEmpty())
            val second = store.addMemory(id, "另一条记忆")
            store.deleteMemory(id, first.id)
            assertEquals(listOf(second.id), store.getMemory(id).memories.map { it.id })
        } finally { store.delete(id) }
    }

    @Test fun importSillyTavernWorldBookAndKeywordConfig() {
        val json = """
            {"entries":{"0":{"comment":"常驻","content":"常驻设定","constant":true},
                        "1":{"comment":"条件","content":"关键设定","key":["猫","小猫"]},
                        "2":{"comment":"关闭","content":"禁用","disable":true}}}
        """.trimIndent()
        val books = TapNestWorldBookImport.parse(json)
        assertEquals(3, books.size)
        assertFalse(books[0].keywordOnly)
        assertTrue(books[1].keywordOnly)
        assertEquals("猫, 小猫", books[1].keywords)
        assertFalse(books[2].enabled)
    }
}
