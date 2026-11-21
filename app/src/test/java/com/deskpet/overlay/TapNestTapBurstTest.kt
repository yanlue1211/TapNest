package com.deskpet.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapNestTapBurstTest {
    @Test fun eachQuietBurstIsSentExactlyOnceAndNeverPerTap() {
        val taps = TapNestTapBurst()
        assertNull(taps.record(100L))
        assertNull(taps.record(250L))
        assertNull(taps.record(580L))
        assertNull(taps.closeIfIdle(3579L))
        assertEquals(3, taps.closeIfIdle(3580L))
        assertNull(taps.closeIfIdle(6000L))
        assertNull(taps.record(6050L))
        assertEquals(1, taps.closeIfIdle(9050L))
    }

    @Test fun newTouchesWhileApiBusyStillFormAnIndependentBatch() {
        val taps = TapNestTapBurst()
        taps.record(0L)
        taps.record(100L)
        assertEquals(2, taps.closeIfIdle(3100L)) // API call #1 still in flight.
        taps.record(3600L)
        taps.record(3750L)
        taps.record(3900L)
        assertEquals(3, taps.closeIfIdle(6900L)) // queued behind #1, not lost.
        taps.record(12000L)
        assertEquals(1, taps.closeIfIdle(15000L))
    }

    @Test fun timeoutDelayedPastNextTapClosesOldBurstWithoutMergingCounts() {
        val taps = TapNestTapBurst()
        taps.record(100L)
        taps.record(200L)
        assertEquals(2, taps.record(3400L))
        assertNull(taps.closeIfIdle(5000L))
        assertEquals(1, taps.closeIfIdle(6400L))
    }

    @Test fun resetOnPetSwitchPreventsOldTapCountFromLeaking() {
        val taps = TapNestTapBurst()
        repeat(6) { taps.record(100L + it * 90L) }
        taps.reset()
        assertNull(taps.closeIfIdle(10000L))
        assertNull(taps.record(10100L))
        assertEquals(1, taps.closeIfIdle(13100L))
    }

    @Test fun boundaryAtExactlyThreeSecondsClosesBurst() {
        val taps = TapNestTapBurst()
        taps.record(100L)
        assertEquals(1, taps.closeIfIdle(3100L))
    }
}
