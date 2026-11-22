package com.deskpet.data

/**
 * A preset speech line is a user-configured UI animation, not a sentence
 * independently spoken by the model. Keep its local origin-tagged record for
 * the chat timeline, but never treat it as an AI assistant utterance.
 *
 * This also protects old backups, whose preset lines were already saved as
 * role="assistant" with origin="bubble".
 */
internal object TapNestConversationPolicy {
    // Ordinary preset dialogue and user-scheduled reminder text are local
    // visuals, not generated words. Old backups already carry these origins.
    fun isFixedSpeech(turn: TapNestChatTurn): Boolean =
        turn.origin == "bubble" || turn.origin == "reminder" ||
            turn.origin == "auto" ||
            // Old versions persisted the scheduler's instructions as a user
            // "event". These are still NOT a conversation or a memory.
            (turn.origin == "event" &&
                turn.content.startsWith("现在可以自然地和用户主动"))

    fun modelContext(turns: List<TapNestChatTurn>): List<TapNestChatTurn> =
        turns.filterNot(::isFixedSpeech)

    fun unsummarized(
        state: TapNestMemoryState,
        throughSequence: Long? = null
    ): List<TapNestChatTurn> = state.turns.filter { turn ->
        turn.sequence > state.lastSummarizedSequence &&
            (throughSequence == null || turn.sequence <= throughSequence) &&
            !isFixedSpeech(turn)
    }

    /**
     * The AUTO summary interval measures model-generated turns, not raw rows.
     * One request with several AI bubbles counts once. Prior backups have no
     * replyId: messages saved together share the same atMillis timestamp.
     */
    fun countGeneratedReplies(turns: List<TapNestChatTurn>): Int =
        turns.asSequence()
            .filter { it.role == "assistant" && it.origin == "chat" }
            .map { if (it.replyId.isNotBlank()) it.replyId else "legacy-${it.atMillis}" }
            .distinct()
            .count()

    fun lastRealSequence(state: TapNestMemoryState): Long =
        modelContext(state.turns).lastOrNull()?.sequence ?: state.lastSummarizedSequence
}
