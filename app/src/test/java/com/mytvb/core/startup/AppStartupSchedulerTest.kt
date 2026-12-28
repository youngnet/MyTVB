package com.mytvb.core.startup

import android.os.Handler
import android.os.MessageQueue
import com.mytvb.core.startup.AppStartupScheduler.Phase
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class AppStartupSchedulerTest {
    private val handler = Mockito.mock(Handler::class.java)
    private val queue = Mockito.mock(MessageQueue::class.java)
    private val scheduler = AppStartupScheduler(handler, queue)
    private val ran = mutableListOf<String>()

    private fun execute() {
        scheduler.addTask("later", Phase.DELAYED, 9_000) { ran += "later" }
            .addTask("idle", Phase.IDLE) { ran += "idle" }
            .addTask("now", Phase.IMMEDIATE) { ran += "now" }
            .execute()
    }

    private fun delayed() = Mockito.mockingDetails(handler).invocations
        .single { it.method.name == "postAtTime" }
        .also { assertSame(scheduler, it.arguments[1]) }
        .arguments[0] as Runnable

    private fun idle() = Mockito.mockingDetails(queue).invocations
        .single { it.method.name == "addIdleHandler" }.arguments[0] as MessageQueue.IdleHandler

    @Test fun destroyRemovesBothKindsOfPendingWorkEvenAfterTheQueueTookACopy() {
        execute()
        val pending = delayed()
        val pendingIdle = idle()
        scheduler.cancel()
        scheduler.cancel()
        Mockito.verify(handler).removeCallbacksAndMessages(scheduler)
        Mockito.verify(queue).removeIdleHandler(pendingIdle)
        pending.run()
        assertFalse(pendingIdle.queueIdle())
        assertEquals(listOf("now"), ran)
    }

    @Test fun activePageRunsEachPhaseOnceAndDoesNotRetainExecutedIdleHandlers() {
        execute()
        execute()
        assertEquals(listOf("now"), ran)
        val pendingIdle = idle()
        assertFalse(pendingIdle.queueIdle())
        delayed().run()
        assertEquals(listOf("now", "idle", "later"), ran)
        scheduler.cancel()
        Mockito.verify(queue, Mockito.never()).removeIdleHandler(pendingIdle)
    }

    @Test fun cancellationDuringImmediateTaskPreventsFurtherScheduling() {
        scheduler.addTask("exit", Phase.IMMEDIATE) { scheduler.cancel() }
        execute()
        assertTrue(ran.isEmpty())
        Mockito.verifyNoInteractions(queue)
        Mockito.verify(handler).removeCallbacksAndMessages(scheduler)
        Mockito.verifyNoMoreInteractions(handler)
    }

    @Test fun cancellingBeforeStartAlsoDiscardsFutureRegistrations() {
        scheduler.cancel()
        execute()
        assertTrue(ran.isEmpty())
        Mockito.verifyNoInteractions(queue)
        Mockito.verify(handler).removeCallbacksAndMessages(scheduler)
        Mockito.verifyNoMoreInteractions(handler)
    }
}
