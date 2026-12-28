package com.mytvb.feature.player.view

import android.view.View
import android.widget.LinearLayout
import com.mytvb.feature.player.danmaku.LiveSuperChatSignal
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class LiveSuperChatQueueTest {
    private val type = LiveSuperChatHostView::class.java
    private val host = Mockito.mock(type, Mockito.CALLS_REAL_METHODS)
    private val pending = linkedMapOf<Long, Any>()
    private val cards = linkedMapOf<Long, Any>()
    private fun set(name: String, value: Any) {
        type.getDeclaredField(name).apply { isAccessible = true }.set(host, value)
    }

    init {
        set("cards", cards)
        // 测试队列，不创建真实的卡片布局。
        set("maxVisible", 0)
        set("pending", pending)
        set("nextExpiryMs", Long.MAX_VALUE)
        set("column", Mockito.mock(LinearLayout::class.java))
        set("tickRunnable", Runnable {})
    }

    private fun enqueue(id: Long, duration: Long = 60) {
        host.show(LiveSuperChatSignal.New(id, "user", "", "text", 30, 1, duration))
    }

    @Test fun aHundredRedeliveriesOccupyOneSlotAndDeletionRemovesItImmediately() {
        repeat(100) { enqueue(42) }
        assertEquals(listOf(42L), pending.keys.toList())
        host.remove(42)
        assertTrue(pending.isEmpty())
        host.remove(42)
        assertTrue(pending.isEmpty())
    }

    @Test fun shortItemsExpireBehindLongerOnesWithoutChangingQueueOrder() {
        fun expire(now: Long) {
            type.getDeclaredMethod("expirePending", Long::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(host, now)
        }
        enqueue(101, 60)
        enqueue(102, 10)
        enqueue(103, 15)
        enqueue(104, 40)
        enqueue(102, 90)
        expire(9_999)
        assertEquals(listOf(101L, 102L, 103L, 104L), pending.keys.toList())
        expire(10_000)
        assertEquals(listOf(101L, 103L, 104L), pending.keys.toList())
        host.remove(103)
        expire(15_000)
        assertEquals(listOf(101L, 104L), pending.keys.toList())
        expire(40_000)
        assertEquals(listOf(101L), pending.keys.toList())
        expire(60_000)
        assertTrue(pending.isEmpty())
    }

    @Test fun hiddenHostAndAlreadyVisibleIdsDoNotQueue() {
        cards[7L] = Any()
        enqueue(7)
        assertTrue(pending.isEmpty())
        cards.clear()
        enqueue(8)
        host.clear()
        Mockito.doReturn(View.GONE).`when`(host).getVisibility()
        enqueue(9)
        assertTrue(pending.isEmpty())
    }
}
