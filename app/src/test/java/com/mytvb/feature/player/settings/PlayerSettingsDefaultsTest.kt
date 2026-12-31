package com.mytvb.feature.player.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSettingsDefaultsTest {

    @Test
    fun collectionFirstIsDefaultAndExistingSelectionsArePreserved() {
        assertEquals(AfterPlayMode.COLLECTION_FIRST, PlayerSettings().afterPlayMode)
        for (value in listOf(null, "", "unknown")) {
            assertEquals(AfterPlayMode.COLLECTION_FIRST, AfterPlayMode.fromSettingValue(value))
        }
        assertEquals(AfterPlayMode.NOTHING, AfterPlayMode.fromSettingValue("什么都不做"))
        assertEquals(AfterPlayMode.RECOMMEND, AfterPlayMode.fromSettingValue("播推荐视频"))
        assertEquals(AfterPlayMode.PLAY_QUEUE, AfterPlayMode.fromSettingValue("播列表中的下一个"))
        assertEquals(AfterPlayMode.NEXT_EPISODE, AfterPlayMode.fromSettingValue("播放合集中的下一个"))
        for (mode in AfterPlayMode.entries) {
            assertEquals(mode, AfterPlayMode.fromSettingValue(mode.settingValue))
        }
    }

    @Test
    fun sponsorBlockIsOnByDefault() {
        assertTrue(PlayerSettings().sponsorBlockEnabled)
    }

    @Test
    fun skipOfficialOpEdIsOnByDefault() {
        assertTrue(PlayerSettings().skipOfficialOpEd)
    }
}
