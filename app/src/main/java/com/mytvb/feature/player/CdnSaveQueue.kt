package com.mytvb.feature.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fixed window, not debounce. A continuous stream must still reach disk. */
internal class CdnSaveQueue(
    private val scope: CoroutineScope,
    private val save: suspend (background: Boolean) -> Boolean
) {
    private var scheduled: Job? = null
    private var writing = false
    private var dirty = false
    private var urgent = false
    private var failures = 0

    @Synchronized fun changed() {
        dirty = true
        failures = 0
        schedule()
    }

    @Synchronized fun background() {
        if (!dirty) return
        urgent = true
        scheduled?.cancel()
        scheduled = null
        schedule()
    }

    private fun schedule() {
        if (scheduled != null || writing) return
        val background = urgent
        val wait = if (background) 0L else 30_000L
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            delay(wait)
            synchronized(this@CdnSaveQueue) {
                if (scheduled !== coroutineContext[Job]) return@launch
                scheduled = null
                writing = true
                dirty = false
                urgent = false
            }
            var done = false
            try {
                done = save(background)
            } finally {
                synchronized(this@CdnSaveQueue) {
                    writing = false
                    if (!done) dirty = true
                    failures = if (done) 0 else failures + 1
                    if (dirty && failures <= 2) schedule()
                }
            }
        }
        scheduled = job
        job.start()
    }
}
