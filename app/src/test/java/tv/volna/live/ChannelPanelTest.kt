package tv.volna.live

import org.junit.Assert.*
import org.junit.Test

class ChannelPanelTest {
    @Test fun savedLayoutKeepsOrderVisibilityAndEdge() {
        val original = PanelLayout()
        val edited = original.move(ChannelTool.SIGNAL,-1).toggle(ChannelTool.TOUR)
            .toggle(ChannelTool.LAYOUT).copy(bottom = true)
        assertEquals(ChannelTool.SIGNAL,edited.order[1])
        assertNotEquals(original,edited)
        assertEquals(edited,PanelLayout.decode(edited.encode()))
        assertEquals(original,PanelLayout.decode(null))
        assertEquals(original,original.move(original.order.first(),-1))
        assertEquals(original,original.move(original.order.last(),1))
    }

    @Test fun loadingUnknownOrDuplicateToolsRetainsEveryActionOnce() {
        assertEquals(PanelLayout(),PanelLayout.decode("old:bottom"))
        val result = PanelLayout.decode("-TOUR,UNKNOWN,TOUR,SIGNAL:bottom")
        assertEquals(ChannelTool.TOUR,result.order.first())
        assertTrue(result.bottom)
        assertEquals(setOf(ChannelTool.SIGNAL),result.visible)
        assertEquals(ChannelTool.entries.size,result.order.size)
        assertEquals(ChannelTool.entries.toSet(),result.order.toSet())
        val hidden = PanelLayout(visible = emptySet())
        assertEquals(hidden, PanelLayout.decode(hidden.encode()))
    }

    @Test fun narrowScreensRespectHiddenActionsAndPreferActiveFilters() {
        val widths = ChannelTool.entries.associateWith { 100 }
        val active = setOf(ChannelTool.SIGNAL,ChannelTool.TOUR)
        val layout = PanelLayout()
        assertTrue(fittingTools(layout,widths,-1,active).isEmpty())
        assertEquals(setOf(ChannelTool.SIGNAL),fittingTools(layout,widths,100,active))
        assertEquals(layout.visible,fittingTools(layout,widths,400,active))
        for (w in 0..860) {
            val shown = fittingTools(layout,widths,w,active)
            assertTrue(shown.sumOf { widths.getValue(it) } <= w)
            assertTrue(shown.all { it in layout.visible })
        }
    }

    @Test fun currentStatusDistinguishesChecksPlaybackAndHistory() {
        val now = 1000000000L
        fun badge(state: Signal, record: PlaybackRecord? = null, frame: Boolean = false, stable: Boolean = false) =
            signalBadge(state,record,now,frame,stable)
        val reliable = PlaybackRecord(time = now - 500,successes = 3)
        assertEquals(SignalBadge.NONE,badge(Signal.UNKNOWN))
        assertEquals(SignalBadge.CHECKING,badge(Signal.CHECKING))
        assertEquals(SignalBadge.RESPONDS,badge(Signal.RESPONDS))
        assertEquals(SignalBadge.VIDEO,badge(Signal.VIDEO))
        assertEquals(SignalBadge.VIDEO,badge(Signal.UNKNOWN,frame = true))
        assertEquals(SignalBadge.STABLE,badge(Signal.VIDEO,stable = true))
        assertEquals(SignalBadge.STABLE,badge(Signal.UNKNOWN,reliable.copy(successes = 1)))
        assertEquals(SignalBadge.RELIABLE,badge(Signal.UNKNOWN,reliable))
        assertEquals(SignalBadge.FAILED,badge(Signal.FAILED,reliable))
        assertEquals(SignalBadge.NONE,badge(Signal.UNKNOWN,reliable.copy(time = now - 604800001)))
        assertEquals(SignalBadge.UNSTABLE,badge(Signal.UNKNOWN,reliable.failed(now).failed(now),frame = true))
    }
}
