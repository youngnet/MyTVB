package com.mytvb.feature.home

import android.view.View
import android.view.ViewTreeObserver
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class InitialFeedLoadTest {
    private val root = Mockito.mock(View::class.java)
    private val observer = Mockito.mock(ViewTreeObserver::class.java)
    private val starts = mutableListOf<String>()

    private fun schedule(): InitialFeedLoad {
        Mockito.`when`(root.viewTreeObserver).thenReturn(observer)
        Mockito.`when`(observer.isAlive).thenReturn(true)
        return InitialFeedLoad(root) { starts += it }.also {
            Mockito.verify(observer).addOnPreDrawListener(it)
        }
    }

    private fun posted(method: String) = Mockito.mockingDetails(root).invocations
        .single { it.method.name == method }.arguments.first() as Runnable

    @Test fun firstDrawRemovesFallbackAndPostsOnlyOnce() {
        val task = schedule()
        val timeout = posted("postDelayed")
        Mockito.verify(root).postDelayed(timeout, 700L)
        assertTrue(task.onPreDraw())
        Mockito.verify(root).removeCallbacks(timeout)
        Mockito.verify(observer).removeOnPreDrawListener(task)
        timeout.run()
        assertTrue(starts.isEmpty())
        posted("post").run()
        assertEquals(listOf("first_pre_draw"), starts)
    }

    @Test fun slowDrawStillLoadsOnceAfterTimeout() {
        val task = schedule()
        posted("postDelayed").run()
        task.onPreDraw()
        posted("post").run()
        assertEquals(listOf("fallback"), starts)
    }

    @Test fun destroyedWhileWaitingRemovesBothTriggers() {
        val task = schedule()
        val timeout = posted("postDelayed")
        task.cancel()
        task.cancel()
        Mockito.verify(root).removeCallbacks(timeout)
        Mockito.verify(observer).removeOnPreDrawListener(task)
        timeout.run()
        task.onPreDraw()
        assertFalse(Mockito.mockingDetails(root).invocations.any { it.method.name == "post" })
    }

    @Test fun destroyedBetweenDrawAndExecutionDiscardsAlreadyQueuedWork() {
        val task = schedule()
        task.onPreDraw()
        val work = posted("post")
        task.cancel()
        Mockito.verify(root).removeCallbacks(work)
        work.run()
        assertTrue(starts.isEmpty())
    }
}
