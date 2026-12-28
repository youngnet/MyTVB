package com.mytvb.core.startup

import android.os.Handler
import android.os.Looper
import android.os.MessageQueue
import android.os.SystemClock
import androidx.annotation.MainThread
import com.mytvb.core.common.log.AppLog

/** 由主页在主线程登记和撤销。每个实例只服务于一次页面创建。 */
class AppStartupScheduler internal constructor(
    private val handler: Handler,
    private val queue: MessageQueue
) {
    constructor() : this(Handler(Looper.getMainLooper()), Looper.getMainLooper().queue)

    enum class Phase { IMMEDIATE, DELAYED, IDLE }

    private data class StartupTask(
        val name: String,
        val phase: Phase,
        val delayMs: Long,
        val action: () -> Unit
    )

    private val tasks = mutableListOf<StartupTask>()
    private val idleHandlers = mutableListOf<MessageQueue.IdleHandler>()
    private var executed = false
    private var cancelled = false

    @MainThread
    fun addTask(
        name: String,
        phase: Phase,
        delayMs: Long = 0,
        action: () -> Unit
    ): AppStartupScheduler {
        if (!executed && !cancelled) tasks.add(StartupTask(name, phase, delayMs, action))
        return this
    }

    @MainThread
    fun execute() {
        if (executed || cancelled) return
        executed = true
        val pending = tasks.toList()
        tasks.clear()
        pending.filter { it.phase == Phase.IMMEDIATE }.forEach { runTask(it) }
        for (task in pending) {
            if (cancelled) return
            when (task.phase) {
                Phase.IMMEDIATE -> Unit
                Phase.DELAYED -> handler.postAtTime(
                    { runTask(task) }, this, SystemClock.uptimeMillis() + task.delayMs
                )
                Phase.IDLE -> {
                    val callback = object : MessageQueue.IdleHandler {
                        override fun queueIdle(): Boolean {
                            idleHandlers.remove(this)
                            runTask(task)
                            return false
                        }
                    }
                    idleHandlers.add(callback)
                    queue.addIdleHandler(callback)
                }
            }
        }
    }

    @MainThread
    fun cancel() {
        if (cancelled) return
        cancelled = true
        tasks.clear()
        handler.removeCallbacksAndMessages(this)
        idleHandlers.forEach(queue::removeIdleHandler)
        idleHandlers.clear()
    }

    private fun runTask(task: StartupTask) {
        // MessageQueue 可能已经复制出本轮待执行的回调，撤销后仍需在入口判定。
        if (cancelled) return
        val startMs = SystemClock.uptimeMillis()
        runCatching { task.action() }.onFailure {
            AppLog.e(TAG, "Startup task '${task.name}' failed", it)
        }
        AppLog.i(TAG, "Task '${task.name}' completed in ${SystemClock.uptimeMillis() - startMs}ms")
    }

    companion object {
        private const val TAG = "AppStartup"
    }
}
