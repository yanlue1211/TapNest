package com.deskpet.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Standalone TapNest AI edition (ordinary APK): all settings and memories belong to this
 * pet and stay in private app storage. Nothing is sent to SullyOS or the GPT edition.
 */
@Serializable
data class AiEndpoint(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = ""
) {
    fun configured() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
}

@Serializable
data class AiMemoryOptions(
    /** Count of uncompressed conversation messages that can be summarized in one batch. */
    val summarizeEvery: Int = 20,
    /** Preserve this many recent raw conversation messages after a successful summary. */
    val keepRecent: Int = 30,
    val latestMemories: Int = 5,
    val vectorRecall: Int = 10
)

@Serializable
data class AiWorldBookEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val enabled: Boolean = true,
    /** Keyword activation examines only the current user input. */
    val keywordOnly: Boolean = false,
    val keywords: String = ""
)

@Serializable
data class TapNestAiSettings(
    val enabled: Boolean = false,
    val tapChat: Boolean = true,
    val minTaps: Int = 1,
    val doubleTapInput: Boolean = true,
    val interactionChat: Boolean = true,
    /** Zero disables automatic speech. */
    val autoSpeakMinutes: Int = 0,
    // Previous "character/voice" field is preserved for existing users.
    val personality: String = "",
    val charProfile: String = "",
    val userProfile: String = "",
    /** Optional real conversation name of the person chatting with this pet. */
    val userDisplayName: String = "",
    val worldSetting: String = "",
    val worldBooks: List<AiWorldBookEntry> = emptyList(),
    val systemPrompt: String = DEFAULT_PET_SYSTEM_PROMPT,
    val showHistoryTimestamps: Boolean = true,
    val timeAwareness: Boolean = true,
    val chat: AiEndpoint = AiEndpoint(),
    /** Empty endpoint means use chat API; non-empty incomplete endpoint is an error. */
    val summary: AiEndpoint = AiEndpoint(),
    val embedding: AiEndpoint = AiEndpoint(
        baseUrl = "https://api.siliconflow.cn/v1",
        model = "BAAI/bge-m3"
    ),
    val memory: AiMemoryOptions = AiMemoryOptions()
)

@Serializable
data class TapNestChatTurn(
    val sequence: Long,
    val role: String,
    val content: String,
    val atMillis: Long,
    /** chat=real conversation; event=interaction; bubble/reminder=user-defined local text. */
    val origin: String = "chat",
    /** One model API answer can contain multiple visible messages; count it once for auto summary. */
    val replyId: String = ""
)

@Serializable
data class TapNestMemory(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val atMillis: Long = System.currentTimeMillis(),
    val vector: List<Float> = emptyList(),
    /** Source conversation span, distinct from this memory's creation timestamp. */
    val sourceStartMillis: Long? = null,
    val sourceEndMillis: Long? = null
)

@Serializable
data class TapNestMemoryState(
    val nextSequence: Long = 1,
    val lastSummarizedSequence: Long = 0,
    val turns: List<TapNestChatTurn> = emptyList(),
    val memories: List<TapNestMemory> = emptyList()
)

/** Synchronized, atomic replacements. Do not silently wipe malformed files. */
class TapNestAiStore(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val root = File(appContext.filesDir, "tapnest_local_ai").also { it.mkdirs() }

    /** The actual per-pet display name comes from the app's canonical pet repository. */
    suspend fun getCharacterName(id: String): String =
        (appContext as? com.deskpet.DeskPetApp)?.petRepository?.getPet(id)
            ?.displayName?.trim()?.takeIf { it.isNotBlank() } ?: "角色"

    private fun folder(petId: String): File {
        require(petId.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) { "角色标识无效" }
        return File(root, petId).also { it.mkdirs() }
    }
    private fun settingsFile(id: String) = File(folder(id), "settings.json")
    private fun memoryFile(id: String) = File(folder(id), "memory.json")

    private fun read(file: File): String? {
        if (!file.exists()) return null
        require(file.isFile && file.length() in 1..8_388_608) { "本地数据文件异常，请保留文件后检查" }
        return file.readText(Charsets.UTF_8)
    }
    private fun write(file: File, contents: String) {
        require(contents.toByteArray(Charsets.UTF_8).size <= 8_388_608) { "本地记忆空间已满，请先导出整理" }
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            temp.writeText(contents, Charsets.UTF_8)
            if (!temp.renameTo(file)) error("保存本地记录失败")
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    @Synchronized fun getSettings(id: String): TapNestAiSettings {
        val raw = read(settingsFile(id)) ?: return TapNestAiSettings()
        return json.decodeFromString<TapNestAiSettings>(raw)
    }

    @Synchronized fun saveSettings(id: String, value: TapNestAiSettings) {
        val safe = value.copy(
            minTaps = value.minTaps.coerceIn(1, 20),
            autoSpeakMinutes = value.autoSpeakMinutes.coerceIn(0, 1440),
            personality = value.personality.take(6000),
            charProfile = value.charProfile.take(6000),
            userProfile = value.userProfile.take(6000),
            userDisplayName = value.userDisplayName.trim().take(50),
            worldSetting = value.worldSetting.take(8000),
            systemPrompt = value.systemPrompt.take(6000),
            worldBooks = value.worldBooks.take(40).map { book ->
                book.copy(
                    id = book.id.take(100),
                    title = book.title.take(80),
                    content = book.content.take(6000),
                    keywords = book.keywords.take(500)
                )
            },
            memory = value.memory.copy(
                summarizeEvery = value.memory.summarizeEvery.coerceIn(2, 200),
                keepRecent = value.memory.keepRecent.coerceIn(0, 200),
                latestMemories = value.memory.latestMemories.coerceIn(0, 20),
                vectorRecall = value.memory.vectorRecall.coerceIn(0, 30)
            )
        )
        write(settingsFile(id), json.encodeToString(safe))
    }

    @Synchronized fun getMemory(id: String): TapNestMemoryState {
        val raw = read(memoryFile(id)) ?: return TapNestMemoryState()
        return json.decodeFromString<TapNestMemoryState>(raw)
    }

    @Synchronized fun appendTurn(id: String, role: String, text: String, origin: String = "chat") {
        appendTurns(id, role, listOf(text), origin)
    }

    /**
     * An AI reply may consist of several SHORT messages from one API call.
     * Commit them atomically, preserving one visible chat bubble per message.
     * This does not modify any previously stored conversations or memory.
     */
    @Synchronized fun appendTurns(
        id: String, role: String, texts: List<String>, origin: String = "chat"
    ) {
        require(role == "user" || role == "assistant")
        require(origin in setOf("chat", "event", "bubble", "reminder"))
        require(texts.isNotEmpty() && texts.size <= 100 && texts.all { it.isNotBlank() }) {
            "聊天消息列表不完整"
        }
        val state = getMemory(id)
        val now = System.currentTimeMillis()
        val batchId = if (role == "assistant" && origin == "chat") UUID.randomUUID().toString() else ""
        val fresh = texts.mapIndexed { index, text ->
            TapNestChatTurn(
                sequence = state.nextSequence + index,
                role = role,
                content = text.take(8000),
                atMillis = now,
                origin = origin,
                replyId = batchId
            )
        }
        val updated = state.copy(
            nextSequence = state.nextSequence + fresh.size,
            turns = state.turns + fresh
        )
        write(memoryFile(id), json.encodeToString(updated))
    }

    @Synchronized fun completeSummary(
        id: String,
        throughSequence: Long,
        text: String,
        keepRecentOverride: Int? = null,
        sourceStartMillis: Long? = null,
        sourceEndMillis: Long? = null
    ) {
        val state = getMemory(id)
        if (throughSequence <= state.lastSummarizedSequence) return
        val keep = (keepRecentOverride ?: getSettings(id).memory.keepRecent).coerceIn(0, 200)
        // Preset lines do not consume the real conversation retention budget.
        // A small separate preset log remains visible in the local chat UI.
        val retain = if (keep == 0) emptySet() else (
            TapNestConversationPolicy.modelContext(state.turns).takeLast(keep) +
                state.turns.filter(TapNestConversationPolicy::isFixedSpeech)
                    .takeLast(keep.coerceAtMost(30))
            ).map { it.sequence }.toSet()
        val updated = state.copy(
            lastSummarizedSequence = throughSequence,
            memories = state.memories + TapNestMemory(
                text = text.take(3000),
                sourceStartMillis = sourceStartMillis,
                sourceEndMillis = sourceEndMillis
            ),
            turns = state.turns.filter { it.sequence > throughSequence || it.sequence in retain }
        )
        write(memoryFile(id), json.encodeToString(updated))
    }

    /** Manual memory edits are lossless; edited text invalidates stale semantic vectors. */
    @Synchronized fun addMemory(id: String, text: String): TapNestMemory {
        val content = text.trim().take(3000)
        require(content.isNotBlank()) { "记忆内容不能为空" }
        val state = getMemory(id)
        val fresh = TapNestMemory(text = content)
        write(memoryFile(id), json.encodeToString(state.copy(memories = state.memories + fresh)))
        return fresh
    }

    @Synchronized fun editMemory(id: String, memoryId: String, text: String): TapNestMemory {
        val content = text.trim().take(3000)
        require(content.isNotBlank()) { "记忆内容不能为空" }
        val state = getMemory(id)
        require(state.memories.any { it.id == memoryId }) { "这条记忆不存在" }
        val edited = state.memories.first { it.id == memoryId }
            .copy(text = content, atMillis = System.currentTimeMillis(), vector = emptyList())
        // An edited memory becomes a recent memory, without changing its stable ID.
        val updated = state.memories.filterNot { it.id == memoryId } + edited
        write(memoryFile(id), json.encodeToString(state.copy(memories = updated)))
        return edited
    }

    @Synchronized fun deleteMemory(id: String, memoryId: String) {
        val state = getMemory(id)
        write(memoryFile(id), json.encodeToString(
            state.copy(memories = state.memories.filterNot { it.id == memoryId })
        ))
    }

    @Synchronized fun setMemoryVector(id: String, memoryId: String, vector: List<Float>, expectedText: String? = null) {
        if (vector.isEmpty() || vector.size > 8192) return
        val state = getMemory(id)
        if (state.memories.none { it.id == memoryId }) return
        val updated = state.copy(memories = state.memories.map {
            if (it.id == memoryId && (expectedText == null || it.text == expectedText)) it.copy(vector = vector) else it
        })
        write(memoryFile(id), json.encodeToString(updated))
    }

    @Synchronized fun delete(id: String) {
        folder(id).deleteRecursively()
    }
}
