package com.deskpet.overlay

/**
 * Pure timing/count policy shared by fixed-line + AI tap interactions.
 *
 * A tap immediately updates local animation/preset speech. Only after three
 * seconds of silence is its whole burst eligible for one model request.
 * Pending model requests do not reset the next burst or consume its taps.
 */
internal class TapNestTapBurst(
    private val idleMillis: Long = 3000L
) {
    init { require(idleMillis > 0L) }

    private var lastAt = -1L
    private var count = 0

    /** Returns a previous closed burst if the timer was delayed by the OS. */
    fun record(atMillis: Long): Int? {
        val expired = if (count > 0 && (atMillis - lastAt >= idleMillis || atMillis < lastAt)) {
            val old = count
            count = 0
            old
        } else null
        count = (count + 1).coerceAtMost(1000)
        lastAt = atMillis
        return expired
    }

    /** Never flush an active tap burst before the full quiet interval. */
    fun closeIfIdle(atMillis: Long): Int? {
        if (count == 0 || atMillis < lastAt || atMillis - lastAt < idleMillis) return null
        val ended = count
        reset()
        return ended
    }

    fun reset() {
        lastAt = -1L
        count = 0
    }
}
