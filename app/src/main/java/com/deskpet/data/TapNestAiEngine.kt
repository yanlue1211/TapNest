package com.deskpet.data

/**
 * Lightweight, per-pet conversation and memory pipeline for the ordinary APK.
 *
 * A successful chat is saved before any optional summarization. A failed summary
 * never deletes chat. Independently configured summarizers never silently use a
 * more expensive fallback. The memory vectorizer is SiliconFlow-compatible.
 */
internal class TapNestAiEngine(private val store: TapNestAiStore) {
    data class Answer(val text: String, val warning: String = "")

    suspend fun reply(petId: String, input: String): Answer {
        val settings = store.getSettings(petId)
        require(settings.enabled) { "此角色尚未开启 API 对话" }
        require(settings.chat.configured()) { "请在伙伴小屋填写对话 API" }
        val message = input.trim().take(8000)
        require(message.isNotEmpty()) { "消息为空" }
        // Save user's actual input even if the network fails, so it isn't lost.
        store.appendTurn(petId, "user", message)
        val memoryBeforeReply = store.getMemory(petId)
        val options = settings.memory
        var warning = ""
        val vector = if (memoryBeforeReply.memories.isNotEmpty() && options.vectorRecall > 0 && settings.embedding.configured()) {
            try { TapNestAiHttp.embed(settings.embedding, message) }
            catch (e: Exception) {
                warning = "硅基流动向量召回暂不可用，已使用最近记忆"
                null
            }
        } else null
        val notes = TapNestMemoryRecall.select(
            memoryBeforeReply.memories, vector,
            options.latestMemories, options.vectorRecall
        )
        val memoryText = notes.joinToString("\n") { note ->
            "- [${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(note.atMillis))}] ${note.text}"
        }.ifBlank { "暂无已整理的长期记忆" }
        val instruction = """
            你是用户在手机桌面上的自定义角色，以自然、口语化的中文对话。
            本次回答会显示在桌宠的短气泡里，尽量简洁。没有明确的屏幕/环境信息时，不要假装看到了屏幕或用户行为。
            不要把猜测当成用户的内心事实，不要替用户下结论。互动事件由用户主动触发。
            ${settings.personality.ifBlank { "保持友善、自然的角色语气。" }}

            【已保存的长期记忆（最近 ${options.latestMemories} 条 + 语义召回至多 ${options.vectorRecall} 条；有重合时去重）】
            $memoryText
        """.trimIndent()
        // Bound model context without deleting the user's stored raw history.
        var contextChars = 0
        val raw = memoryBeforeReply.turns.takeLast(options.keepRecent.coerceIn(1, 80))
            .asReversed().takeWhile {
                contextChars += it.content.length
                contextChars <= 24_000
            }.asReversed().map { it.role to it.content }
        val answer = TapNestAiHttp.chat(settings.chat, instruction, raw)
        store.appendTurn(petId, "assistant", answer)
        // Return immediately. Summarization is scheduled independently by the overlay
        // after this reply has been saved, without delaying the visible speech bubble.
        return Answer(answer, warning)
    }

    suspend fun summarizeIfNeeded(id: String) {
        val settings = store.getSettings(id)
        if (!settings.enabled) return
        val options = settings.memory
        val state = store.getMemory(id)
        // The summary threshold counts NEW messages, independent of the raw
        // history retention setting. Already-summarized recent turns may remain
        // visible as raw context, but the sequence waterline prevents re-summary.
        val eligible = state.turns.filter { it.sequence > state.lastSummarizedSequence }
        if (eligible.size < options.summarizeEvery) return
        // Do not clear any older turns until the configured summary API has succeeded.
        val summaryApi = if (
            settings.summary.baseUrl.isBlank() &&
            settings.summary.apiKey.isBlank() &&
            settings.summary.model.isBlank()
        ) settings.chat else settings.summary
        require(summaryApi.configured()) { "专属记忆总结 API 配置不完整" }
        // Never advance the summary watermark past text that was not actually
        // sent to the model. A batch may be shorter than N for very long messages.
        val batch = mutableListOf<TapNestChatTurn>()
        var remainingChars = 18_000
        for (turn in eligible) {
            val estimate = turn.content.length + 60
            if (estimate > remainingChars) break
            batch.add(turn)
            remainingChars -= estimate
        }
        if (batch.isEmpty()) return
        val text = batch.joinToString("\n") { "${it.role} @ ${it.atMillis}: ${it.content}" }
        val summary = TapNestAiHttp.chat(
            summaryApi,
            """
                你是轻量记忆整理器。阅读真实聊天，提取稳定偏好、重要经历、关系变化及值得保留的约定。
                严禁推测未说出的事实、推断情绪为事实或重复同一要点。保持时间和人物准确。
                用简洁的中文整理一条可长期召回的记忆；若无重要内容，保留一句客观的谈话主题即可。
                只输出记忆正文，不要解释流程。
            """.trimIndent(),
            listOf("user" to text.take(20000))
        )
        val before = state.memories.map { it.id }.toSet()
        store.completeSummary(id, batch.last().sequence, summary)
        val fresh = store.getMemory(id).memories.lastOrNull { it.id !in before } ?: return
        if (settings.embedding.configured()) {
            // The text memory is already committed; a vector failure must not
            // be misreported as a failed summary or cause duplicate summaries.
            try {
                val vector = TapNestAiHttp.embed(settings.embedding, fresh.text)
                store.setMemoryVector(id, fresh.id, vector)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* Memory remains usable through recent recall. */ }
        }
    }
}
