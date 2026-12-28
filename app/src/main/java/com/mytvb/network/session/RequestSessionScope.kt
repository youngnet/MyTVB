package com.mytvb.network.session

import kotlinx.coroutines.CancellationException

/** Opaque process-local identity. Credentials never enter cache keys or diagnostics. */
data class RequestSessionSnapshot(val generation: Long)

class SessionScopeTracker {
    private var inputs: List<String>? = null
    @Volatile
    internal var generation = 0L
        private set

    @Synchronized
    fun capture(credentials: List<String>): RequestSessionSnapshot {
        if (inputs != credentials) {
            inputs = credentials.toList()
            generation++
        }
        return RequestSessionSnapshot(generation)
    }

    /** Also records A -> B -> A transitions between two capture calls. */
    @Synchronized
    fun invalidate() {
        generation++
    }
}

class StaleSessionException : CancellationException("Request belongs to an obsolete session")

object RequestSessionScope {
    private val tracker = SessionScopeTracker()

    @Volatile
    private var credentials: () -> List<String> = { emptyList() }

    fun configure(provider: () -> List<String>) {
        credentials = provider
        tracker.invalidate()
    }

    fun capture(): RequestSessionSnapshot = tracker.capture(credentials())

    /** 快速观察已经发生的登录变更，不扫描 Cookie。网络结果校验仍须调用 isCurrent。 */
    internal val observedGeneration: Long get() = tracker.generation

    fun invalidate() = tracker.invalidate()

    fun isCurrent(snapshot: RequestSessionSnapshot): Boolean = snapshot == capture()

    fun requireCurrent(snapshot: RequestSessionSnapshot) {
        if (!isCurrent(snapshot)) throw StaleSessionException()
    }
}
