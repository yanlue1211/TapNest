package com.deskpet.data

/**
 * Lightweight, per-pet conversation and memory pipeline for the ordinary APK.
 *
 * A successful chat is saved before any optional summarization. A failed summary
 * never deletes chat. Independently configured summarizers never silently use a
 * more expensive fallback. The memory vectorizer is SiliconFlow-compatible.
 */
internal class TapNestAiEngine(private val store: TapNestAiStore) {
    data class Answer(
        val text: String,
        val warning: String = "",
        /** Only filled for ordinary APK floating bubbles; never leak JSON to chat history. */
        val bubbles: List<String> = emptyList()
    )
    data class ManualSummaryResult(val batches: Int, val lastSummarizedSequence: Long)

    companion object {
        // Shared across overlay and in-app chat: don't charge twice for racing summaries.
        private val summaryMutex = kotlinx.coroutines.sync.Mutex()
    }

    suspend fun reply(
        petId: String,
        input: String,
        origin: String = "chat",
        bubbleFormat: Boolean = false
    ): Answer {
        val settings = store.getSettings(petId)
        require(settings.enabled) { "此角色尚未开启 API 对话" }
        require(settings.chat.configured()) { "请在伙伴小屋填写对话 API" }
        val message = input.trim().take(8000)
        require(message.isNotEmpty()) { "消息为空" }
        // Save user's actual input even if the network fails, so it isn't lost.
        store.appendTurn(petId, "user", message, origin)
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
        // The user-owned identity, world book and time layers exist only in AI mode.
        val instruction = TapNestAiPrompt.build(settings, notes, message) +
            if (bubbleFormat) "\n\n" + TapNestAiBubbleFormat.systemInstruction else ""
        var contextChars = 0
        // Fixed speeches are user-written local presets, not model dialogue.
        // Filter BEFORE takeLast so hundreds of taps cannot squeeze real
        // conversation out of the model's recent history window.
        val history = TapNestConversationPolicy.modelContext(memoryBeforeReply.turns)
            .takeLast(options.keepRecent.coerceIn(1, 80))
            .asReversed().takeWhile {
                contextChars += it.content.length
                contextChars <= 24_000
            }.asReversed()
        val raw = TapNestAiPrompt.history(settings, history)
        val rawAnswer = TapNestAiHttp.chat(settings.chat, instruction, raw)
        val bubbleReply = if (bubbleFormat) TapNestAiBubbleFormat.parse(rawAnswer) else null
        val answer = bubbleReply?.historyText ?: rawAnswer
        if (bubbleFormat && bubbleReply != null) {
            // All messages from ONE paid generation are saved together in one
            // atomic file replacement. The daily chat shows true separate bubbles
            // without ever showing the JSON envelope or splitting the model turn
            // into additional API calls.
            store.appendTurns(petId, "assistant", bubbleReply.messageLines)
        } else {
            store.appendTurn(petId, "assistant", answer)
        }
        // Text history is the readable speech, never the JSON envelope. The UI
        // continues to show its own conventional natural-language text replies.
        return Answer(answer, warning, bubbleReply?.bubbles ?: emptyList())
    }

    suspend fun summarizeIfNeeded(id: String) {
        summaryMutex.lock()
        try { summarizeOneBatch(id, force = false, keepRecentOverride = null, upperSequence = null) }
        finally { summaryMutex.unlock() }
    }

    /**
     * Explicit button only: summarize every not-yet-summarized message, in safe
     * sequential batches. The selected raw-turn retention applies to this run only.
     * Successful batches are committed even if a later provider call fails.
     */
    suspend fun summarizeAllUnsummarized(
        id: String,
        keepRecent: Int,
        onBatchCompleted: suspend (Int) -> Unit = {}
    ): ManualSummaryResult {
        val safeKeep = keepRecent.coerceIn(0, 200)
        summaryMutex.lock()
        try {
            // Snapshot the boundary at button press. New messages arriving later
            // remain unsummarized and cannot keep a paid loop running forever.
            val initial = store.getMemory(id)
            // Preset-only rows are visual chat activity and never cost a
            // summary API call or keep the manual loop running forever.
            val boundary = TapNestConversationPolicy.lastRealSequence(initial)
            var batches = 0
            while (TapNestConversationPolicy.unsummarized(
                store.getMemory(id), boundary
            ).isNotEmpty()) {
                val before = store.getMemory(id)
                val result = summarizeOneBatch(
                    id, force = true, keepRecentOverride = safeKeep, upperSequence = boundary
                )
                check(result) { "仍有未总结消息但无法继续分批，未删除原聊天" }
                batches++
                onBatchCompleted(batches)
                val after = store.getMemory(id)
                check(after.lastSummarizedSequence > before.lastSummarizedSequence) {
                    "记忆整理进度没有推进，已停止，避免重复调用"
                }
            }
            return ManualSummaryResult(batches, store.getMemory(id).lastSummarizedSequence)
        } finally { summaryMutex.unlock() }
    }

    private suspend fun summarizeOneBatch(
        id: String,
        force: Boolean,
        keepRecentOverride: Int?,
        upperSequence: Long?
    ): Boolean {
        val settings = store.getSettings(id)
        require(settings.enabled) { "请先开启 AI 模式" }
        val options = settings.memory
        val state = store.getMemory(id)
        // The summary threshold counts NEW messages, independent of the raw
        // history retention setting. Already-summarized recent turns may remain
        // visible as raw context, but the sequence waterline prevents re-summary.
        val eligible = TapNestConversationPolicy.unsummarized(state, upperSequence)
        if (eligible.isEmpty() || (!force && eligible.size < options.summarizeEvery)) return false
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
        require(batch.isNotEmpty()) { "存在超过单次总结长度的消息，未删除原聊天；请手动整理此段记录" }
        val text = batch.joinToString("\n") { "${it.role} [${it.origin}] @ ${it.atMillis}: ${it.content}" }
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
        store.completeSummary(id, batch.last().sequence, summary, keepRecentOverride)
        val fresh = store.getMemory(id).memories.lastOrNull { it.id !in before } ?: return false
        if (settings.embedding.configured()) {
            // The text memory is already committed; a vector failure must not
            // be misreported as a failed summary or cause duplicate summaries.
            try {
                val vector = TapNestAiHttp.embed(settings.embedding, fresh.text)
                store.setMemoryVector(id, fresh.id, vector, fresh.text)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* Memory remains usable through recent recall. */ }
        }
        return true
    }
}
