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
        val charName = store.getCharacterName(petId)
        val userName = settings.userDisplayName.ifBlank { "你" }
        // The auto-speaker's internal schedule instruction isn't something
        // the actual person said or an observed event. Don't contaminate
        // chat, recall or memory with it. Actual generated speech is saved.
        if (origin != "auto") store.appendTurn(petId, "user", message, origin)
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
         // The user-owned identity, world book and time layers exist only in AI mode.
        val instruction = TapNestAiPrompt.build(
            settings, notes, message, charName = charName, userName = userName
        ) +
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
        val raw = TapNestAiPrompt.history(
            settings, history, charName = charName, userName = userName
        ) + if (origin == "auto") listOf(
            "user" to "【只触发一次主动发言】" + message
        ) else emptyList()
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
        // Only actual model generations trigger automatic summarization.
        // One generation containing several spoken bubbles still counts ONCE.
        // Interactions/user messages remain context in the eventual summary,
        // but neither those nor fixed preset/reminder lines consume the quota.
        val generatedReplies = TapNestConversationPolicy.countGeneratedReplies(eligible)
        if (eligible.isEmpty() || (!force && generatedReplies < options.summarizeEvery)) return false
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
        val charName = store.getCharacterName(id)
        val userName = settings.userDisplayName.ifBlank { "你" }
        val zone = java.util.TimeZone.getDefault()
        val text = TapNestMemoryTimeline.formatSummaryInput(batch, charName, userName, zone)
        val sourceStart = batch.first().atMillis
        val sourceEnd = batch.last().atMillis
        val summary = TapNestAiHttp.chat(
            summaryApi,
            """
                请把下面${charName}与${userName}的真实聊天，整理为${charName}自己的长期记忆。
                只用${charName}的第一人称“我”叙述；提到另一方时直接叫“${userName}”。
                提取值得长期保留的稳定偏好、重要经历、关系变化和已作约定。
                不要写成外部旁观者的第三人称报告，不要出现技术身份、扮演身份、
                模型调用过程、谁以何种身份作出回复，或任何聊天软件的角色标签。
                对话记录的时间使用手机本地时区 ${zone.id}；
                本段原对话为 ${TapNestMemoryTimeline.time(sourceStart, zone)} 至
                ${TapNestMemoryTimeline.time(sourceEnd, zone)}。
                这只是谈话发生时间，不等于每件被回忆的事发生的时间。
                记录中有明确日期时保留日期；只有相对时间词时结合原话当时的时间理解。
                区分已经发生的经历、正在发生的事情与未来约定，禁止把过去再次当成现在，
                不要把不确定的猜测、未说出的情绪或未确认的计划写成事实。
                只输出一条简洁、自然的第一人称记忆正文；如果没有重要内容，
                也用第一人称简短记录一次客观的谈话主题。不要解释整理过程。
            """.trimIndent(),
            // The protocol requires role=user for this data payload. Actual
            // participants are named in the content and resulting memory.
            listOf("user" to text.take(20000))
        )
        val before = state.memories.map { it.id }.toSet()
        store.completeSummary(
            id, batch.last().sequence, summary, keepRecentOverride,
            sourceStartMillis = sourceStart, sourceEndMillis = sourceEnd
        )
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
