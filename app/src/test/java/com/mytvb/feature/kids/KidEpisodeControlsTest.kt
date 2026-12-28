package com.mytvb.feature.kids

import android.view.View
import android.view.ViewGroup
import com.mytvb.feature.player.view.MyPlayerView
import com.mytvb.feature.player.view.PlayerControlFocusCoordinator
import org.junit.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class KidEpisodeControlsTest {
    private val view = mock(MyPlayerView::class.java)

    @Test fun sharedFocusCoordinatorReturnsToTheSameButtonOrPlayAtTheEnds() {
        val play = mock(View::class.java)
        val previous = mock(View::class.java)
        val next = mock(View::class.java)
        val back = mock(View::class.java)
        val other = mock(View::class.java)
        val focus = PlayerControlFocusCoordinator(
            buttonPlay = play, buttonPrevious = previous, buttonNext = next, buttonBack = back,
            buttonRewind = other, buttonFastForward = other, buttonDmSwitch = other,
            buttonMirror = other, buttonSettings = other, buttonChooseEpisode = other,
            buttonMore = other, buttonUpInfo = other, buttonComment = other, buttonSubtitle = other,
            buttonRelated = other, buttonRepeat = other, buttonLiveSettings = other,
            buttonRefresh = other, buttonLine = other, buttonClose = other, buttonPlaySpeed = other,
            buttonVideoQuality = other, timeBar = other, bottomBar = mock(ViewGroup::class.java)
        )
        `when`(view.isControllerFullyVisible()).thenReturn(true)
        doAnswer { focus.rememberCurrentFocusTarget() }.`when`(view).rememberCurrentFocusTarget()
        doAnswer { focus.restoreRememberedFocus() }.`when`(view).restoreRememberedFocus()
        val order = inOrder(next, previous, play)
        fun step(button: View, target: Int) {
            `when`(previous.isFocused).thenReturn(button === previous)
            `when`(next.isFocused).thenReturn(button === next)
            `when`(previous.isEnabled).thenReturn(target > 0)
            `when`(next.isEnabled).thenReturn(target < 2)
            view.updateKidEpisodeControls(target, lastIndex = 2, fromNavigation = true)
        }
        step(next, 1)
        order.verify(next).requestFocus()
        step(next, 2)
        order.verify(play).requestFocus()
        step(previous, 1)
        order.verify(previous).requestFocus()
        step(previous, 0)
        order.verify(play).requestFocus()
        verify(back, never()).requestFocus()
    }

    @Test fun steppingInEitherDirectionKeepsFocusInTheVisibleControls() {
        `when`(view.isControllerFullyVisible()).thenReturn(true)
        val order = inOrder(view)
        // 第二集 → 第三集 → 末集 → 第三集 → 第二集 → 首集
        for (index in listOf(2, 3, 2, 1, 0)) {
            view.updateKidEpisodeControls(index, lastIndex = 3, fromNavigation = true)
            order.verify(view).rememberCurrentFocusTarget()
            order.verify(view).showHideNextPrevious(index > 0, index < 3)
            order.verify(view).setEpisodeNavigationEnabled(index > 0, index < 3)
            order.verify(view).restoreRememberedFocus()
            order.verify(view).resetControllerHideCallbacks()
        }
        verify(view, never()).hideController()
        verify(view, never()).requestFocus()
    }

    @Test fun startingOrAutoAdvancingDoesNotKeepAnOldButtonSelected() {
        `when`(view.isControllerFullyVisible()).thenReturn(true)
        view.updateKidEpisodeControls(1, lastIndex = 3, fromNavigation = false)
        verify(view).hideController()
        verify(view).requestFocus()
        verify(view, never()).restoreRememberedFocus()
    }

    @Test fun mediaKeyWithHiddenControlsDoesNotStealFocusForAButton() {
        `when`(view.isControllerFullyVisible()).thenReturn(false)
        view.updateKidEpisodeControls(2, lastIndex = 3, fromNavigation = true)
        verify(view).showHideNextPrevious(true, true)
        verify(view, never()).rememberCurrentFocusTarget()
        verify(view, never()).restoreRememberedFocus()
        verify(view, never()).showController()
    }
}
