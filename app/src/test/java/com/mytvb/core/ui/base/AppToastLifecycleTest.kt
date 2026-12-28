package com.mytvb.core.ui.base

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.WindowManager
import android.widget.TextView
import com.mytvb.R
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class AppToastLifecycleTest {
    private fun calls(target: Any, name: String) =
        Mockito.mockingDetails(target).invocations.filter { it.method.name == name }
    private fun field(name: String) =
        AppToast::class.java.getDeclaredField(name).apply { isAccessible = true }.get(AppToast)

    private val wm = Mockito.mock(WindowManager::class.java)
    private val activity = Mockito.mock(Activity::class.java)
    private val callbacks: Application.ActivityLifecycleCallbacks

    init {
        val res = Mockito.mock(Resources::class.java)
        Mockito.`when`(activity.resources).thenReturn(res)
        Mockito.`when`(res.displayMetrics).thenReturn(DisplayMetrics())
        Mockito.`when`(activity.getSystemService(Context.WINDOW_SERVICE)).thenReturn(wm)
        Mockito.`when`(activity.getString(R.string.comment_liked_toast)).thenReturn("OK")
        val app = Mockito.mock(Application::class.java)
        AppToast.install(app)
        callbacks = calls(app, "registerActivityLifecycleCallbacks").single().arguments[0]
            as Application.ActivityLifecycleCallbacks
        callbacks.onActivityResumed(activity)
    }

    @After fun cleanup() {
        callbacks.onActivityPaused(activity)
        callbacks.onActivityDestroyed(activity)
    }

    private fun views() = Mockito.mockConstruction(TextView::class.java) { view, construction ->
        val animator = Mockito.mock(ViewPropertyAnimator::class.java, Mockito.RETURNS_SELF)
        Mockito.`when`(view.animate()).thenReturn(animator)
        Mockito.`when`(view.context).thenReturn(construction.arguments().first() as Context)
        Mockito.`when`(view.isAttachedToWindow).thenReturn(true)
    }

    @Test fun delayedEndOfFirstWindowCannotDismissSecondWindow() {
        val anchor = Mockito.mock(View::class.java)
        val token = Mockito.mock(IBinder::class.java)
        Mockito.`when`(anchor.windowToken).thenReturn(token)
        views().use { constructed ->
            fun show() = AppToast.showOnWindow(anchor, activity, R.string.comment_liked_toast)
            show()
            val first = constructed.constructed().single()
            val hide = field("windowToastHide") as Runnable
            hide.run()
            val done = calls(first.animate(), "withEndAction").single().arguments[0] as Runnable
            show()
            val second = constructed.constructed().last()
            hide.run()
            done.run()
            assertEquals(2, calls(wm, "addView").size)
            assertEquals(listOf(first), calls(wm, "removeView").map { it.arguments[0] })
            val current = field("windowToastHide") as Runnable
            callbacks.onActivityPaused(activity)
            current.run()
            assertNull(field("windowToastHide"))
            assertNull(field("windowToast"))
            assertEquals(listOf(first, second), calls(wm, "removeView").map { it.arguments[0] })
        }
    }

    private fun host(owner: Activity, attached: Boolean = true): ViewGroup {
        val host = Mockito.mock(ViewGroup::class.java)
        Mockito.`when`(host.isAttachedToWindow).thenReturn(attached)
        Mockito.`when`(host.context).thenReturn(owner)
        AppToast.attachHost(host)
        return host
    }

    @Test fun dialogsKeepOrderAndOnlyForegroundAttachedHostsAreEligible() {
        fun top(owner: Activity?) = AppToast::class.java.getDeclaredMethod("topHost", Activity::class.java)
            .apply { isAccessible = true }.invoke(AppToast, owner)
        val first = host(activity)
        val second = host(activity)
        val otherActivity = Mockito.mock(Activity::class.java)
        val other = host(otherActivity)
        val detached = host(activity, attached = false)
        AppToast.attachHost(first)
        assertNull(top(null))
        assertSame(second, top(activity))
        Mockito.verify(detached).isAttachedToWindow
        assertSame(other, top(otherActivity))
        AppToast.detachHost(second)
        assertSame(first, top(activity))
        callbacks.onActivityDestroyed(otherActivity)
        assertNull(top(otherActivity))
        callbacks.onActivityDestroyed(activity)
        assertNull(top(activity))
    }

    @Test fun ordinaryMessagesStayOnThePageThatCreatedThem() {
        val decor = host(activity)
        views().use {
            AppToast.show(activity, "ordinary")
            Mockito.`when`(activity.isFinishing).thenReturn(true)
            callbacks.onActivityPaused(activity)
            assertEquals(1, calls(decor, "addView").size)
            assertNull(field("overlay"))
            assertNull(field("pendingRelay"))
        }
    }

    @Test fun onlyExplicitErrorsAreRelayedOnceToTheNextPage() {
        // 真实窗口会持有 decor。测试也要保持引用，否则弱引用可能在构造提示前被回收。
        val originalHost = host(activity)
        val next = Mockito.mock(Activity::class.java)
        val resources = activity.resources
        Mockito.`when`(next.resources).thenReturn(resources)
        views().use {
            AppToast.show(activity, "ordinary")
            val stale = field("overlayHide") as Runnable
            AppToast.show(activity, "error", relayOnFinish = true)
            stale.run()
            Mockito.`when`(activity.isFinishing).thenReturn(true)
            callbacks.onActivityPaused(activity)
            assertNull(field("overlay"))
            assertNotNull(field("pendingRelay"))
            assertEquals(2, calls(originalHost, "addView").size)
            callbacks.onActivityDestroyed(activity)

            val nextHost = host(next)
            try {
                callbacks.onActivityResumed(next)
                assertNull(field("pendingRelay"))
                (field("pendingRelayDispatch") as Runnable).run()
                assertNull(field("pendingRelayDispatch"))
                val relayed = calls(nextHost, "addView").single().arguments[0] as TextView
                Mockito.verify(relayed).setText("error")
                Mockito.`when`(next.isFinishing).thenReturn(true)
                callbacks.onActivityPaused(next)
                assertNull(field("pendingRelay"))
            } finally {
                callbacks.onActivityDestroyed(next)
            }
        }
    }
}
