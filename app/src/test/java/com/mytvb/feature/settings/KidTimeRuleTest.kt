package com.mytvb.feature.settings

import com.mytvb.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KidTimeRuleTest {
    @Test fun onlyPartialLimitsOfferTheMissingSetting() {
        assertNull(KidTimeRule(0, 0).missingTitle)
        assertNull(KidTimeRule(30, 10).missingTitle)
        assertEquals(R.string.watch_time_limit, KidTimeRule(0, 10).missingTitle)
        assertEquals(R.string.rest_time_limit, KidTimeRule(30, 0).missingTitle)
    }
}
