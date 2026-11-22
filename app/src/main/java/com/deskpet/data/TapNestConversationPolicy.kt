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
    fun isFixedSpeech(turn: TapNestChatTurn): Boolean = turn.origin == "bubble"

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

    fun lastRealSequence(state: TapNestMemoryState): Long =
        modelContext(state.turns).lastOrNull()?.sequence ?: state.lastSummarizedSequence
}
