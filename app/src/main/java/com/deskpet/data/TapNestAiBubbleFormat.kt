package com.deskpet.data

import org.json.JSONObject

/**
 * Overlay-only speech protocol. The stored chat history is ALWAYS readable
 * text, not the transport JSON. In-app chat and summary APIs stay plain text.
 */
internal data class TapNestBubbleReply(
    val historyText: String,
    val bubbles: List<String>,
    /** Original model message boundaries (unmodified, for atomic local chat storage). */
    val messageLines: List<String>
)

internal object TapNestAiBubbleFormat {
    const val MAX_BUBBLE_CHARS = 60
    const val MAX_VISIBLE_BUBBLES = 12
    private const val MAX_VISIBLE_CHARS = 900
    private const val MORE_NOTICE = "后面还有～完整回复可以在日常聊天框看。"
    private const val BAD_FORMAT_NOTICE = "这次回复格式没对上，完整内容已保存在日常聊天框。"

    /**
     * Deliberately strict: malformed JSON must not be displayed as raw braces,
     * escaped quotes or an incomplete list in the desktop speech bubble.
     * Parsing is local, costs no provider request and never drops stored text.
     */
    fun parse(raw: String): TapNestBubbleReply {
        val response = raw.trim()
        val unwrapped = if (response.startsWith("```") && response.endsWith("```")) {
            response.substringAfter('\n', response)
                .removeSuffix("```").trim()
        } else response
        // Some providers prepend a phrase or append a note despite a strict
        // system prompt. Extract the one JSON object when its messages key is
        // present, instead of displaying literal JSON punctuation on desktop.
        val transportLike = unwrapped.contains("\"messages\"") && unwrapped.contains('{')
        val firstBrace = unwrapped.indexOf('{')
        val lastBrace = unwrapped.lastIndexOf('}')
        val candidate = if (transportLike && firstBrace >= 0 && lastBrace > firstBrace) {
            unwrapped.substring(firstBrace, lastBrace + 1)
        } else unwrapped
        var transportMalformed = false
        val lines = if (candidate.startsWith("{")) {
            try {
                val root = JSONObject(candidate)
                val messages = root.optJSONArray("messages")
                if (messages == null || messages.length() == 0) {
                    transportMalformed = true
                    emptyList()
                } else {
                    (0 until messages.length()).map { index ->
                        val item = messages.opt(index)
                        require(item is String && item.isNotBlank()) {
                            "桌宠气泡 JSON 每条消息必须是非空字符串"
                        }
                        item.trim()
                    }
                }
            } catch (_: Exception) {
                transportMalformed = true
                emptyList()
            }
        } else if (transportLike) {
            transportMalformed = true
            emptyList()
        } else listOf(response)

        if (transportMalformed) return TapNestBubbleReply(
            response, listOf(BAD_FORMAT_NOTICE), listOf(response)
        )

        val normalized = lines.filter { it.isNotBlank() }
        val history = normalized.joinToString("\n").ifBlank { response }
        // A model may ignore the requested max length. Split locally instead
        // of showing ellipses or slicing off the rest of an individual message.
        val pieces = normalized.flatMap { splitForBubble(it) }
        val limited = mutableListOf<String>()
        var displayedChars = 0
        for (piece in pieces) {
            if (limited.size >= MAX_VISIBLE_BUBBLES || displayedChars + piece.length > MAX_VISIBLE_CHARS) break
            limited.add(piece)
            displayedChars += piece.length
        }
        if (limited.isEmpty()) limited.add("完整回复已保存在日常聊天框。")
        if (limited.size < pieces.size) {
            if (limited.size >= MAX_VISIBLE_BUBBLES) limited.removeAt(limited.lastIndex)
            limited.add(MORE_NOTICE)
        }
        return TapNestBubbleReply(
            history, limited,
            normalized.takeIf { it.isNotEmpty() && it.size <= 100 } ?: listOf(history)
        )
    }

    private fun splitForBubble(input: String): List<String> {
        val content = input.trim()
        if (content.isEmpty()) return emptyList()
        val pieces = mutableListOf<String>()
        var rest = content
        while (rest.isNotBlank()) {
            if (rest.length <= MAX_BUBBLE_CHARS) {
                pieces.add(rest)
                break
            }
            val prefix = rest.take(MAX_BUBBLE_CHARS)
            // Prefer natural pause points when the model violates the format.
            // Keep punctuation in the previous bubble, never silently delete.
            val boundary = prefix.indexOfLast { it in "。！？!?；;，,、\n" }
                .takeIf { it >= MAX_BUBBLE_CHARS / 3 }?.plus(1) ?: MAX_BUBBLE_CHARS
            pieces.add(prefix.take(boundary).trim())
            rest = rest.drop(boundary).trimStart()
        }
        return pieces.filter { it.isNotBlank() }
    }

    val systemInstruction: String = """
【桌面气泡输出协议｜仅本次桌宠悬浮窗回复】
以自然、口语化的短句为主，不要一次说很长的段落，也不要写旁白、动作说明或思考过程。
如果确实想一次说好几句，可以由你自主决定使用多个气泡；不要为了凑数量强行拆句。
你必须且只能输出一个合法 JSON 对象，结构严格为：
{"messages":["第一条完整的短句","第二条完整的短句"]}
messages 是非空字符串数组，一次通常 1～4 条，每条尽量不超过 45 个汉字，最多 60 字。
只说一句也必须用相同格式，例如 {"messages":["在呢，怎么啦？"]}。
多个气泡按数组顺序依次发出，不要在 JSON 外添加任何解释、Markdown 代码围栏、序号或其他字段。
每条是角色真正说出口的话，不要放角色名、时间戳、表情标签、旁白、内心独白、<think>、XML、额外前后缀。
双引号、换行、反斜杠必须按 JSON 标准转义；不要写单引号 JSON、不要漏掉括号或逗号。
格式是通信要求，不属于角色台词。你不能对用户念出这些规则。
""".trimIndent()
}

/** A multi-message model turn holds the bubble exclusively until all items finish. */
internal object TapNestSpeechTiming {
    const val BETWEEN_AI_MESSAGES_MS = 1000L
    fun dwellMs(text: String): Long = (2100L + text.length * 40L).coerceIn(2200L, 5600L)
}
