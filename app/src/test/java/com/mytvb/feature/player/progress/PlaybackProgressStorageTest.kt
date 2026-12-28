package com.mytvb.feature.player.progress

import com.mytvb.network.security.MemoryPrefs
import com.mytvb.model.user.UserDetailInfoModel
import com.mytvb.network.session.SessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaybackProgressStorageTest {
    private val store = PlaybackProgressStore
    private val prefs = MemoryPrefs()

    @Before fun setUp() = store.attach(prefs)

    @Test fun guestRequiresConfirmedLogoutAndSignedInUserNeedsMatchingIdentity() {
        val loggedIn = SessionState.LoggedIn(UserDetailInfoModel(mid = 12L, isLogin = true))
        assertEquals(0L, store.resolveOwner(SessionState.LoggedOut, false, null, false))
        assertNull(store.resolveOwner(SessionState.LoggedOut, false, null, true))
        assertNull(store.resolveOwner(SessionState.LoggedOut, true, 12L, false))
        assertNull(store.resolveOwner(SessionState.CookieOnly, true, null, false))
        assertNull(store.resolveOwner(loggedIn, true, 13L, false))
        assertNull(store.resolveOwner(loggedIn, false, 12L, false))
        assertEquals(12L, store.resolveOwner(SessionState.CookieOnly, true, 12L, false))
        assertEquals(12L, store.resolveOwner(loggedIn, true, 12L, false))
    }

    @Test fun ownerChangingDuringDiskReadDoesNotExposeThePreviousProfile() {
        var account = 1L
        prefs.store["BV"] = 17_000L
        store.configure({ account }) { id ->
            if (id == 1L) prefs.also { account = 2L } else MemoryPrefs()
        }
        assertEquals(0L, store.getPosition("BV"))
        assertEquals(0L, store.getPosition("BV"))
    }

    @Test fun tenThousandVideosStayBoundedAndNewestPagesSurviveUnorderedReload() {
        for (i in 1..5_000) store.savePosition("BV$i", i.toLong(), 18_000L, 300_000L)
        for (i in 5_001..10_000) store.rememberWatchedPage("BV$i", i.toLong())
        assertEquals(4096, prefs.store.keys.count { it.startsWith("last_page:") })
        assertEquals(4096, prefs.store.keys.count { !it.startsWith("last_page:") })
        assertEquals(0L, store.getLastWatchedCid("BV1"))
        assertEquals(0L, store.getPosition("BV1"))
        assertEquals(18_000L, store.getPosition("BV5000", 5000L))
        assertEquals(10_000L, store.getLastWatchedCid("BV10000"))
        val reloaded = MemoryPrefs()
        prefs.store.entries.reversed().forEach { reloaded.store[it.key] = it.value }
        store.attach(reloaded)
        store.rememberWatchedPage("BV10001", 10_001L)
        assertEquals(0L, store.getLastWatchedCid("BV5905"))
        assertEquals(5906L, store.getLastWatchedCid("BV5906"))
        assertEquals(10_000L, store.getLastWatchedCid("BV10000"))
        assertEquals(8192, reloaded.store.size)
    }

    @Test fun aSingleUpdateWritesOnceAndRepeatedCompleteOrUnchangedPositionsDoNotWrite() {
        store.savePosition("BV1", 1, 22_000L, 100_000L)
        assertEquals(1, prefs.commits)
        repeat(30) { store.savePosition("BV1", 1, 22_000L, 100_000L) }
        assertEquals(1, prefs.commits)
        store.savePosition("BV1", 1, 96_000L, 100_000L)
        assertEquals(2, prefs.commits)
        repeat(30) { store.savePosition("BV1", 1, 99_000L, 100_000L) }
        assertEquals(2, prefs.commits)
        assertEquals(1L, store.getLastWatchedCid("BV1"))
        assertEquals(0L, store.getPosition("BV1", 1))
        assertEquals(0L, store.getPosition("BV1"))
    }

    @Test fun veryShortWatchKeepsThePageAndNoOtherPagesPositionLeaks() {
        store.savePosition("BV", 2, 35_000L, 100_000L)
        store.savePosition("BV", 3, 1_000L, 100_000L)
        store.attach(prefs)
        assertEquals(3L, store.getLastWatchedCid("BV"))
        assertEquals(0L, store.getPosition("BV", 3))
        assertEquals(35_000L, store.getPosition("BV", 2))
        store.savePosition("BV", 2, 95_000L, 100_000L)
        assertEquals(95_000L, store.getPosition("BV", 2))
    }

    @Test fun returningToAnOlderPageRenewsItsPlaceEvenWithTheSameCid() {
        for (i in 1..4096) store.rememberWatchedPage("BV$i", i.toLong())
        store.rememberWatchedPage("BV1", 1L)
        store.attach(prefs)
        store.rememberWatchedPage("BV4097", 4097L)
        assertEquals(1L, store.getLastWatchedCid("BV1"))
        assertEquals(0L, store.getLastWatchedCid("BV2"))
    }

    @Test fun usersGuestAndUnresolvedLoginHaveSeparateStorage() {
        var account: Long? = null
        val profiles = mutableMapOf<Long, MemoryPrefs>()
        store.configure({ account }) { id -> profiles.getOrPut(id) { MemoryPrefs() } }
        store.savePosition("BV", 1, 15_000, 100_000)
        assertTrue(profiles.isEmpty())
        account = 1L
        store.savePosition("BV", 11, 11_000, 100_000)
        account = 2L
        assertEquals(0L, store.getPosition("BV", 11))
        assertEquals(0L, store.getLastWatchedCid("BV"))
        store.savePosition("BV", 22, 45_000, 100_000)
        account = 0L
        assertEquals(0L, store.getPosition("BV"))
        store.savePosition("BV", 33, 8_000, 100_000)
        account = null
        assertEquals(0L, store.getLastWatchedCid("BV"))
        store.clearPosition("BV", 11L)
        account = 1L
        assertEquals(11_000L, store.getPosition("BV", 11))
        assertEquals(11L, store.getLastWatchedCid("BV"))
        account = 2L
        assertEquals(22L, store.getLastWatchedCid("BV"))
        account = 0L
        assertEquals(8_000L, store.getPosition("BV"))
        assertEquals(setOf(0L, 1L, 2L), profiles.keys)
    }

    @Test fun invalidRecordsAreIgnoredAndOversizedStoresAreTrimmedOnLoad() {
        prefs.store["invalid"] = "not a position"
        prefs.store["last_page:bad"] = -3L
        for (i in 1..4500) {
            prefs.store["BV$i"] = 7_000L
            prefs.store["last_page:BV$i"] = i.toLong()
        }
        store.attach(prefs)
        assertEquals(0L, store.getPosition("invalid"))
        assertEquals(0L, store.getLastWatchedCid("bad"))
        assertEquals(8192, prefs.store.size)
        assertEquals(1, prefs.commits)
        store.attach(prefs)
        assertEquals(1, prefs.commits)
    }
}
