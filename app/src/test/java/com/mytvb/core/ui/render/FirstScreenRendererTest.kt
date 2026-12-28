package com.mytvb.core.ui.render

import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class FirstScreenRendererTest {
    private val tags = mutableMapOf<Int, Any?>()
    private val queue = mutableListOf<Runnable>()
    private val events = mutableListOf<String>()
    private val recycler = Mockito.mock(RecyclerView::class.java) { call ->
        val args = call.arguments
        when (call.method.name) {
            "getHeight" -> 200
            "getTag" -> tags[args[0] as Int]
            "setTag" -> { tags[args[0] as Int] = args[1]; null }
            "postDelayed" -> queue.add(args[0] as Runnable)
            "removeCallbacks" -> queue.remove(args[0] as Runnable)
            else -> Mockito.RETURNS_DEFAULTS.answer(call)
        }
    }

    private fun render(name: String, onFrame: () -> Unit = {}): () -> Unit {
        lateinit var commit: () -> Unit
        FirstScreenRenderer.render(
            recyclerView = recycler, page = "test", items = (1..12).toList(),
            startMs = 0, source = "sample", spanCount = 2, itemHeightPx = 100,
            setItems = { items, done ->
                assertEquals((1..6).toList(), items)
                commit = done
            },
            appendItems = { items ->
                assertEquals((7..12).toList(), items)
                events.add("$name:append")
            },
            onFirstBatchCommitted = { events.add("$name:commit") },
            onFirstFrame = { events.add("$name:frame"); onFrame() }
        )
        return commit
    }

    @Test fun anOldCommitCannotReplaceTheCurrentPagesPendingAppend() {
        val old = render("old")
        render("new").invoke()
        old()
        queue.toList().forEach { it.run() }
        assertEquals(listOf("new:commit", "new:frame", "new:append"), events)
    }

    @Test fun aReplacementFromTheFirstFrameCallbackOwnsTheRemainingRows() {
        render("old") { render("new").invoke() }.invoke()
        queue.toList().forEach { it.run() }
        assertEquals(listOf("old:commit", "old:frame", "new:commit", "new:frame", "new:append"), events)
    }

    @Test fun cancellingBeforeCommitDropsBothTheCallbackAndTheRemainingRows() {
        val commit = render("old")
        FirstScreenRenderer.cancel(recycler, "test", "changed")
        commit()
        assertTrue(events.isEmpty())
        assertTrue(queue.isEmpty())
    }

    @Test fun cancellingAnAlreadyQueuedAppendAlsoRejectsACopiedRunnable() {
        render("old").invoke()
        val pending = queue.single()
        FirstScreenRenderer.cancel(recycler, "test", "destroy")
        pending.run()
        assertTrue(queue.isEmpty())
        assertEquals(listOf("old:commit", "old:frame"), events)
    }

    @Test fun switchingListsBeforeAnAlreadyScheduledPreDrawSkipsTheOldFrame() {
        FirstScreenRenderer.render(
            recyclerView = recycler, page = "test", items = (1..12).toList(),
            startMs = 1, source = "old", spanCount = 2, itemHeightPx = 100,
            setItems = { _, commit -> commit() },
            appendItems = { events.add("old:append") },
            onFirstFrame = { events.add("old:frame") }
        )
        val draw = Mockito.mockingDetails(recycler).invocations
            .single { it.method.name == "post" }.arguments[0] as Runnable
        render("new").invoke()
        draw.run()
        queue.toList().forEach { it.run() }
        assertEquals(listOf("new:commit", "new:frame", "new:append"), events)
    }
}
