package com.mytvb.feature.home

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.StaleSessionException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationSessionTest {
    @get:Rule val directory = TemporaryFolder()
    private val context = Mockito.mock(Context::class.java)
    private fun repo(): RecommendFeedRepository {
        Mockito.`when`(context.applicationContext).thenReturn(context)
        Mockito.`when`(context.noBackupFilesDir).thenReturn(directory.root)
        return RecommendFeedRepository(context)
    }

    private fun page(id: String) = RecommendFeedRepository.NetworkPage(
        items = listOf(VideoModel(bvid = id, title = id)),
        hasMore = true, rawCount = 1, requestFreshIdx = 1, requestFetchRow = 1, source = "sample"
    )

    @Test(timeout = 10_000) fun preloadAndVisiblePageShareWorkButManualRefreshWins() = runBlocking {
        val repository = repo()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val preload = async(start = CoroutineStart.UNDISPATCHED) {
            repository.getOrLoadFirstPage(24) {
                started.complete(Unit)
                release.await()
                page("old")
            }
        }
        started.await()
        val visible = async(start = CoroutineStart.UNDISPATCHED) {
            repository.getOrLoadFirstPage(24) { error("duplicate request") }
        }
        val fresh = page("manual")
        repository.updatePreloadedFirstPage(fresh, RequestSessionScope.capture(), 24)
        release.complete(Unit)
        assertSame(fresh, preload.await())
        assertSame(fresh, visible.await())
        assertSame(fresh, repository.getOrLoadFirstPage(24) { error("ignored refresh") })
    }

    @Test(timeout = 10_000) fun firstPagesRespectSizeLoginAndMode() = runBlocking {
        val repository = repo()
        val first = repository.getOrLoadFirstPage(24) { page("first") }
        assertSame(first, repository.getOrLoadFirstPage(24) { error("unnecessary fetch") })
        val small = page("small")
        assertSame(small, repository.getOrLoadFirstPage(8) { small })
        RequestSessionScope.invalidate()
        val second = page("second")
        assertSame(second, repository.getOrLoadFirstPage(8) { second })
        repository.clearForModeSwitch()
        val third = page("third")
        assertSame(third, repository.getOrLoadFirstPage(8) { third })
        directory.newFile("kid_mode")
        try {
            repository.getOrLoadFirstPage(8) { error("kid mode must skip normal feed") }
            fail("kid mode must ignore the warm result")
        } catch (_: StaleSessionException) {
            // 切换少儿模式后，即使普通列表已有结果也不能返回。
        }
    }

    @Test(timeout = 10_000) fun anEmptyPreloadDoesNotPreventAnotherFirstPageRequest() = runBlocking {
        val repository = repo()
        val empty = page("none").copy(items = emptyList(), rawCount = 0)
        assertSame(empty, repository.getOrLoadFirstPage(24) { empty })
        val next = page("next")
        assertSame(next, repository.getOrLoadFirstPage(24) { next })
        assertSame(next, repository.getOrLoadFirstPage(24) { error("not cached") })
    }

    @Test(timeout = 10_000) fun oldAccountCannotReturnOrCacheLateResults() = runBlocking {
        val repository = repo()
        try {
            repository.getOrLoadFirstPage(24) {
                RequestSessionScope.invalidate()
                page("obsolete")
            }
            fail("late result accepted")
        } catch (_: StaleSessionException) {
            val fresh = page("current")
            assertSame(fresh, repository.getOrLoadFirstPage(24) { fresh })
        }
    }

    @Test fun accountChangesDiscardRenderedItemsAndRepeatedSignalsAreHarmless() = runBlocking {
        val repository = repo()
        val settings = Mockito.mock(AppSettingsDataStore::class.java)
        Mockito.`when`(settings.getCachedString("minor_protection")).thenReturn("关")
        startKoin { modules(module { single { settings } }) }
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val model = RecommendViewModel(repository, Mockito.mock(RecommendDislikeFeedback::class.java), context)
        try {
            suspend fun load(id: String) {
                repository.updatePreloadedFirstPage(page(id), RequestSessionScope.capture(), 24)
                model.loadInitial()
                val state = withTimeout(5_000) { model.uiState.first { !it.loadingInitial } }
                assertEquals(listOf(id), state.items.map { it.bvid })
            }
            load("first")
            assertFalse(model.resetIfAccountChanged())
            assertTrue(model.hasLoadedInitial)
            RequestSessionScope.invalidate()
            assertTrue(model.resetIfAccountChanged())
            assertFalse(model.hasLoadedInitial)
            assertTrue(model.uiState.value.items.isEmpty())
            assertFalse(model.resetIfAccountChanged())
            load("next")
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
            stopKoin()
        }
    }
}
