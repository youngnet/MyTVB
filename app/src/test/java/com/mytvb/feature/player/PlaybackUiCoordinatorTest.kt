package com.mytvb.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackUiCoordinatorTest {

    @Test
    fun ambientChromeShowsSlimTimelineWhenBottomProgressIsEnabledFromInitialState() {
        val coordinator = PlaybackUiCoordinator()

        coordinator.syncAmbientChrome(showBottomProgressBar = true)

        assertEquals(PlaybackUiCoordinator.ChromeState.Hidden, coordinator.chromeState)
        assertEquals(PlaybackUiCoordinator.BottomOccupant.SlimTimeline, coordinator.bottomOccupant)
        assertEquals(PlaybackUiCoordinator.HudState.Ambient, coordinator.hudState)
        assertEquals(PlaybackUiCoordinator.FocusOwner.PlayerRoot, coordinator.focusOwner)
    }

    @Test
    fun ambientChromeHidesBottomOccupantWhenBottomProgressIsDisabled() {
        val coordinator = PlaybackUiCoordinator()
        coordinator.syncAmbientChrome(showBottomProgressBar = true)

        coordinator.syncAmbientChrome(showBottomProgressBar = false)

        assertEquals(PlaybackUiCoordinator.BottomOccupant.None, coordinator.bottomOccupant)
    }

    @Test
    fun backFromRelatedTrayOnlyClosesTrayWhileControlsAreHidden() {
        val coordinator = PlaybackUiCoordinator()
        coordinator.syncAmbientChrome(showBottomProgressBar = true)
        coordinator.onRelatedPanelShown()
        assertEquals(PlaybackUiCoordinator.PanelState.Related, coordinator.panelState)
        assertEquals(PlaybackUiCoordinator.FocusOwner.Panel, coordinator.focusOwner)
        coordinator.handleBackPress(
            isSettingShowing = false,
            hideSetting = { error("No settings") },
            isEndPanelShowing = false,
            dismissEndPanel = { error("No end panel") },
            isAutoPlayPending = false,
            cancelAutoPlayAndShowEndPanel = { error("No autoplay") },
            isControllerFullyVisible = false,
            hideController = { error("Controller already hidden") },
            hidePanel = { coordinator.onRelatedPanelHidden() },
            exitPlayer = { error("Back should keep playing") }
        )
        assertEquals(PlaybackUiCoordinator.PanelState.None, coordinator.panelState)
    }

    @Test
    fun tvRelatedRowShowsFourCoversAndPeeksAtNextOne() {
        for (width in listOf(960, 1280, 1920, 3840)) {
            val inset = width * 70 / 1920
            val card = relatedCardWidth(width, inset, tv = true)
            val safeWidth = width - inset * 2
            assertEquals(4, safeWidth / card)
            assertEquals(0.25, (safeWidth % card).toDouble() / card, 0.03)
        }
        assertEquals(216, relatedCardWidth(1080, 15, tv = false))
    }

    @Test
    fun backPressOnEndPanelDismissesPanelInsteadOfExiting() {
        // issue#168：播完推荐页按返回=收页回控制栏，不再直接退出播放器
        val coordinator = PlaybackUiCoordinator()
        var dismissed = false
        var cancelledAutoplay = false
        var hidController = false
        var exited = false

        coordinator.handleBackPress(
            isSettingShowing = false,
            hideSetting = {},
            isEndPanelShowing = true,
            dismissEndPanel = { dismissed = true },
            isAutoPlayPending = true,
            cancelAutoPlayAndShowEndPanel = { cancelledAutoplay = true },
            isControllerFullyVisible = true,
            hideController = { hidController = true },
            hidePanel = {},
            exitPlayer = { exited = true },
        )

        assertEquals(true, dismissed)
        assertEquals(false, cancelledAutoplay)
        assertEquals(false, hidController)
        assertEquals(false, exited)
    }
}
