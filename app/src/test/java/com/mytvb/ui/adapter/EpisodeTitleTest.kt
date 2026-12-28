package com.mytvb.ui.adapter

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.style.ImageSpan
import android.widget.TextView
import com.mytvb.core.ui.view.PlayingEqualizerDrawable
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class EpisodeTitleTest {
    private val label = Mockito.mock(TextView::class.java)
    private val position = Mockito.mock(TextView::class.java)
    private val defaults = Mockito.mock(ColorStateList::class.java)

    init {
        val theme = Mockito.mock(Resources.Theme::class.java)
        val context = Mockito.mock(Context::class.java)
        val resources = Mockito.mock(Resources::class.java)
        Mockito.`when`(label.context).thenReturn(context)
        Mockito.`when`(context.theme).thenReturn(theme)
        Mockito.`when`(label.resources).thenReturn(resources)
        Mockito.`when`(label.textColors).thenReturn(defaults)
        Mockito.`when`(position.textColors).thenReturn(defaults)
    }

    @Test fun prefetchIsIdleAndReattachmentResumesWithoutRebinding() {
        val title = EpisodeTitle(label, position)
        title.bind("Title", true)
        val icon = EpisodeTitle::class.java.getDeclaredField("icon").apply { isAccessible = true }
            .get(title) as PlayingEqualizerDrawable
        assertFalse(icon.isRunning)
        title.onViewAttachedToWindow(label)
        assertTrue(icon.isRunning)
        title.onViewDetachedFromWindow(label)
        assertFalse(icon.isRunning)
        title.onViewAttachedToWindow(label)
        assertTrue(icon.isRunning)
        title.bind("Other", false)
        assertFalse(icon.isRunning)
        title.onViewAttachedToWindow(label)
        assertFalse(icon.isRunning)
        Mockito.verify(label).setTextColor(defaults)
        Mockito.verify(position).setTextColor(defaults)
    }

    @Test fun rebindingAnEmptyCurrentTitleStopsAndDoesNotRestartTheIcon() {
        Mockito.`when`(label.isAttachedToWindow).thenReturn(true)
        val title = EpisodeTitle(label)
        title.bind("Title", true)
        val icon = EpisodeTitle::class.java.getDeclaredField("icon").apply { isAccessible = true }
            .get(title) as PlayingEqualizerDrawable
        assertTrue(icon.isRunning)
        title.bind("", true)
        title.onViewAttachedToWindow(label)
        assertFalse(icon.isRunning)
    }

    @Test fun preAndroidTenSpanMatchesLineCenterEvenWithExtraLineSpacing() {
        val icon = Mockito.mock(Drawable::class.java)
        val bounds = Mockito.mock(Rect::class.java)
        val canvas = Mockito.mock(Canvas::class.java)
        Mockito.`when`(bounds.height()).thenReturn(26)
        Mockito.`when`(icon.bounds).thenReturn(bounds)
        val span = EpisodeTitle::class.java.getDeclaredMethod("centeredIcon", Drawable::class.java)
            .apply { isAccessible = true }.invoke(EpisodeTitle(label), icon) as ImageSpan
        span.draw(canvas, "Title", 0, 1, 7f, 50, 82, 94, Mockito.mock(Paint::class.java))
        Mockito.verify(canvas).translate(7f, 59f)
        Mockito.verify(icon).draw(canvas)
        Mockito.verify(canvas).restore()
    }
}
