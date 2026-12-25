package com.mytvb.core.common.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceProfileTest {
    @Test fun traceContainsOnlyKnownFieldsAndSeparatesProcesses() {
        val id = "play-12345-1"
        assertEquals("PLAYBACK_TRACE trace=45-play-12345-1 step=play_confirm +20ms source=CONTINUATION",
            DeviceProfile.formatTrace(id, "play_confirm", 20, true, 45))
        assertEquals("PLAYBACK_TRACE trace=46-play-12345-1 step=first_frame +24ms",
            DeviceProfile.formatTrace(id, "first_frame", 24, true, 46))
    }

    @Test fun rejectsUntrustedIdentifiersStepsAndDurations() {
        val id = "play-12345-1"
        for (bad in listOf("", "https://private", "$id token=secret", "$id\n", "play-1-2-3")) {
            assertNull(DeviceProfile.formatTrace(bad, "first_frame", 0, false, 1))
        }
        assertNull(DeviceProfile.formatTrace(id, "first_frame title=private", 0, false, 1))
        assertNull(DeviceProfile.formatTrace(id, "first_frame", -1, false, 1))
    }
}
