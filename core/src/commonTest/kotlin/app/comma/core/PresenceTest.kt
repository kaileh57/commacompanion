package app.comma.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PresenceTest {
    private val start = 1_000_000_000L
    private val state = CompanionState(createdAt = start)
    private fun offline(id: String) = state.copy(selected = id)

    @Test fun liveLinkShowsLatency() = assertEquals("Local · 4 ms", state.presence(start))

    @Test fun demoOfflineDeviceWasSeenADayAgo() {
        val civic = state.fleet.first { !it.online }
        assertEquals("Last seen a day ago", offline(civic.id).presence(start))
    }

    @Test fun droppingTheLinkStampsLastSeen() {
        val v = state.current.link(ConnectionState.Offline, start)
        val next = state.copy(fleet = state.fleet.map { if (it.id == v.id) v else it })
        assertEquals("Last seen just now", next.presence(start + 5_000))
        assertEquals("Last seen 12 min ago", next.presence(start + 12 * 60_000))
        assertEquals("Last seen 3 hr ago", next.presence(start + 3 * 3_600_000))
        assertEquals("Last seen 4 days ago", next.presence(start + 4 * 86_400_000L))
    }

    @Test fun reconnectingClearsLastSeen() {
        val v = state.current.link(ConnectionState.Offline, start).link(ConnectionState.Lte, start + 1)
        assertEquals(null, v.seen)
    }
}
