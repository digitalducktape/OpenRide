package dev.digitalducktape.openride.core.telemetry

import dev.digitalducktape.openride.core.sensor.ConnectionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `ride_end`'s props for Back and the class's end, and its floating-card props (#100): whether the overlay was blocked, shown or used, and how. */
@OptIn(ExperimentalCoroutinesApi::class)
class RideTelemetryTrackerOverlayTest {
    private var blocked: OverlayUse? = null
    private var clock = 0L

    private fun TestScope.begun(type: RideType = RideType.JUST_RIDE) = RideTelemetryTracker(
        MutableStateFlow<ConnectionState>(ConnectionState.Unavailable), MutableStateFlow(true), MutableStateFlow(false),
        MutableStateFlow<Boolean?>(null), { false }, backgroundScope,
        overlayBlocked = { blocked }, now = { clock },
    ).also { it.begin(type); runCurrent() }

    @Test fun neverShownSaysWhyItWasBlocked() = runTest {
        blocked = OverlayUse.NO_PERMISSION
        assertEquals(OverlayUse.NO_PERMISSION, begun().end().overlay)
        blocked = OverlayUse.OFF
        assertEquals(OverlayUse.OFF, begun().end().overlay)
        blocked = null
        val s = begun().end()
        assertEquals(OverlayUse.NOT_SHOWN, s.overlay)
        assertEquals(OverlayView.NONE, s.overlayView)
        assertEquals(EndedFrom.APP, s.endedFrom)
    }

    @Test fun shownReportsTheViewItSpentLongestIn() = runTest {
        val t = begun()
        t.overlayShowing(OverlayView.ROW); clock += 60_000
        t.overlayShowing(OverlayView.FULL); clock += 10_000
        t.overlayShowing(null); clock += 500_000 // back in OpenRide: not counted
        t.overlayShowing(OverlayView.FULL); clock += 20_000
        val s = t.end()
        assertEquals(OverlayUse.SHOWN, s.overlay)
        assertEquals(OverlayView.ROW, s.overlayView)
    }

    @Test fun shownWinsOverASettingTurnedOffLater() = runTest {
        val t = begun()
        t.overlayShowing(OverlayView.BUBBLE); clock += 1_000
        blocked = OverlayUse.OFF
        assertEquals(OverlayUse.SHOWN, t.end().overlay)
    }

    @Test fun tappingTheCardIsUseAndEndingFromItIsRecorded() = runTest {
        val t = begun()
        t.overlayShowing(OverlayView.ROW)
        t.markOverlayUsed()
        assertEquals(OverlayUse.USED, t.end().overlay)

        val u = begun()
        u.overlayShowing(OverlayView.FULL)
        u.markEndedFromOverlay()
        val s = u.end()
        assertEquals(OverlayUse.USED, s.overlay)
        assertEquals(EndedFrom.OVERLAY, s.endedFrom)
    }

    @Test fun eachRideStartsClean() = runTest {
        val t = begun()
        t.overlayShowing(OverlayView.ROW); clock += 1_000
        t.markEndedFromOverlay()
        t.end()
        t.begin(RideType.CLASS); runCurrent()
        val s = t.end()
        assertEquals(OverlayUse.NOT_SHOWN, s.overlay)
        assertEquals(EndedFrom.APP, s.endedFrom)
    }

    @Test fun theLastBackAnswerAndTheFirstClassFinishAreSent() = runTest {
        val t = begun(RideType.CLASS)
        t.markBack(BackUse.STAYED)
        t.markBack(BackUse.PAUSED)
        t.markClassFinish(ClassFinishChoice.KEPT_RIDING)
        t.markClassFinish(ClassFinishChoice.AUTO_SAVED)
        val s = t.end()
        assertEquals(BackUse.PAUSED, s.back)
        assertEquals(ClassFinishChoice.KEPT_RIDING, s.classFinish)

        t.begin(RideType.CLASS); runCurrent()
        val next = t.end()
        assertEquals(BackUse.NOT_USED, next.back)
        assertNull(next.classFinish)
    }

    @Test fun onlyClassesHaveAClassFinishAndGamesHaveNoBack() = runTest {
        val ride = begun().also { it.markClassFinish(ClassFinishChoice.FINISHED) }.end()
        assertEquals(BackUse.NOT_USED, ride.back)
        assertNull(ride.classFinish)
        assertNull(begun(RideType.GAMES).also { it.markBack(BackUse.END) }.end().back)
    }

    @Test fun theRaceIsSentAsItWasLeft() = runTest {
        val t = begun()
        t.markRace(hidden = false)
        t.markRace(hidden = true)
        assertEquals(RaceUse.HIDDEN, t.end().race)
        t.begin(RideType.CLASS); runCurrent()
        assertEquals(RaceUse.NONE, t.end().race)
        assertNull(begun(RideType.GAMES).end().race)
    }

    @Test fun gamesRidesLeaveTheOverlayOut() = runTest {
        val t = begun(RideType.GAMES)
        t.overlayShowing(OverlayView.ROW)
        val s = t.end()
        assertNull(s.overlay)
        assertNull(s.overlayView)
        assertNull(s.endedFrom)
    }
}
