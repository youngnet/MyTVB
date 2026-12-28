package com.mytvb.network.cookie

import android.content.Context
import android.content.SharedPreferences
import com.mytvb.network.security.EncryptedFields
import com.mytvb.network.security.BiliTokens
import com.mytvb.core.common.log.DeviceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.network.security.SessionStorageCipher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.koin.mp.KoinPlatform

class CookieManager internal constructor(
    private val scope: CoroutineScope,
    private val seal: (String) -> String?,
    private val open: (String) -> String
) : CookieJar {
    constructor() : this(CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SessionStorageCipher::encrypt, SessionStorageCipher::decrypt)

    private val webCookieManager: android.webkit.CookieManager by lazy {
        android.webkit.CookieManager.getInstance().apply {
            setAcceptCookie(true)
        }
    }
    
    private val appSettings: AppSettingsDataStore get() = KoinPlatform.getKoin().get()
    private val cookieCache = ConcurrentHashMap<String, CopyOnWriteArrayList<Cookie>>()
    private var legacyCleanup: (() -> Unit)? = null
    private var recovery: Job? = null
    private var pending: Job? = null
    private lateinit var fields: EncryptedFields
    private var locked = false
    @Volatile private var generation = 0L
    private val requestGeneration = ThreadLocal<Long>()

    // OkHttp's bridge applies response cookies on this same call thread.
    internal val sessionGuard = okhttp3.Interceptor { chain ->
        val previous = requestGeneration.get()
        requestGeneration.set(generation)
        try {
            chain.proceed(chain.request())
        } finally {
            if (previous == null) requestGeneration.remove() else requestGeneration.set(previous)
        }
    }

    @Volatile
    private var lastCookieCleanupTime = 0L

    companion object {
        private const val TAG = "CookieManager"
        private const val KEY_COOKIES = "cookies"
        private const val JAR = "cookie_jar"
        private const val MIGRATED = "jar_version"
        private const val SESSION_PREFS_NAME = "network_session_store"
        private const val KEY_PROTECTED_COOKIE_BACKUP = "protected_cookie_backup"
        private const val COOKIE_CLEANUP_INTERVAL_MS = 5 * 60 * 1000L
        private val PROTECTED_COOKIE_NAMES = setOf(
            "SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "x-bili-gaia-vtoken"
        )
    }
    
    @Synchronized
    fun init(context: Context, syncWebViewCookies: Boolean = true) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("bili_cookies", Context.MODE_PRIVATE)
        val backup = app.getSharedPreferences(SESSION_PREFS_NAME, Context.MODE_PRIVATE)
        val tokens = BiliTokens.open(app)
        val legacy = appSettings.getCachedStringSet(KEY_COOKIES)
        restore(prefs, backup, tokens, legacy) {
            appSettings.remove(KEY_COOKIES, DeviceProfile.Source.LEGACY)
        }
        if (syncWebViewCookies && !tokens.getBoolean(BiliTokens.LOGGED_OUT, false) && !locked) syncFromWebView()
    }

    @Synchronized internal fun restore(
        prefs: SharedPreferences, backup: SharedPreferences, tokens: SharedPreferences,
        legacy: Set<String>, removeLegacy: suspend () -> Unit
    ) {
        fields = EncryptedFields(prefs, seal, open, scope)
        val loggedOut = tokens.getBoolean(BiliTokens.LOGGED_OUT, false)
        val copy = backup.getStringSet(KEY_PROTECTED_COOKIE_BACKUP, null).orEmpty()
        if (copy.isNotEmpty() || legacy.isNotEmpty()) legacyCleanup = {
            if (copy.isNotEmpty()) backup.edit().remove(KEY_PROTECTED_COOKIE_BACKUP).commit()
            if (legacy.isNotEmpty()) scope.launch {
                runCatching { removeLegacy() }.onFailure { AppLog.w(TAG, "legacy cookie cleanup deferred") }
            }
        }
        fun load() {
            cookieCache.clear()
            locked = false
            if (prefs.contains(MIGRATED)) {
                val payload = fields.read(JAR)
                locked = prefs.contains(JAR) && payload == null
                if (payload != null) {
                    runCatching {
                        val array = JSONArray(payload)
                        for (i in 0 until array.length()) parseCookie(array.getString(i))?.let(::upsertCookie)
                    }.onFailure {
                        locked = true
                        cookieCache.clear()
                    }
                }
            } else {
                val token = tokens.getString(BiliTokens.KEY_APP_ACCESS_TOKEN, null).orEmpty()
                val local = copy.isNotEmpty() || (token.startsWith("v1:") && open(token).isNotEmpty())
                importLegacy(legacy, local)
                if (!hasSessionCookie() && copy.isNotEmpty()) importLegacy(copy, true)
                if (hasSessionCookie()) locked = false
                if (!locked && (legacy.isNotEmpty() || copy.isNotEmpty())) {
                    val payload = snapshot()
                    DeviceProfile.requested(DeviceProfile.Source.SESSION, DeviceProfile.Write.SET)
                    if (!store(payload) || fields.read(JAR) != payload) return
                }
            }
            if (!locked && prefs.contains(MIGRATED)) finishLegacyCleanup()
        }
        if (loggedOut) {
            if (prefs.contains(JAR) || !prefs.contains(MIGRATED)) clearCookies()
            finishLegacyCleanup()
            return
        }
        load()
        if (locked) recovery = scope.launch {
            for (wait in listOf(1_000L, 5_000L, 30_000L)) {
                delay(wait)
                synchronized(this@CookieManager) {
                    if (!locked || recovery !== coroutineContext[Job]) return@launch
                    load()
                }
            }
        }
    }

    private fun finishLegacyCleanup() {
        legacyCleanup?.invoke()
        legacyCleanup = null
    }

    private fun importLegacy(records: Set<String>, local: Boolean) {
        val decoded = mutableMapOf<String, String>()
        for (encoded in records) {
            val name = encoded.substringBefore('=')
            val raw = encoded.substringBefore(';').substringAfter('=', "")
            if (name in PROTECTED_COOKIE_NAMES && raw.startsWith("v1:")) {
                val value = open(raw)
                if (value.isEmpty()) {
                    if (name == "SESSDATA") locked = true
                } else decoded[encoded] = encoded.replaceFirst("=$raw", "=$value")
            }
        }
        // Do not import plaintext device identifiers from old settings-only backups.
        if (!local && decoded.isEmpty()) return
        for (encoded in records) {
            val name = encoded.substringBefore('=')
            if (name in PROTECTED_COOKIE_NAMES && encoded.startsWith("$name=v1:") && encoded !in decoded) continue
            parseCookie(decoded[encoded] ?: encoded)?.let(::upsertCookie)
        }
    }

    @Synchronized internal fun isPersisted() = ::fields.isInitialized && !locked && !fields.hasPending()

    fun saveCookies(cookieStrings: List<String>) = saveCookieObjects(cookieStrings.mapNotNull(::parseCookie))

    @Synchronized
    fun saveCookieObjects(cookies: List<Cookie>) {
        DeviceProfile.requested(DeviceProfile.Source.SESSION, DeviceProfile.Write.SET)
        if (locked && cookies.none { it.name == "SESSDATA" && isCookieActive(it) }) {
            DeviceProfile.skipped(DeviceProfile.Write.SET, DeviceProfile.Source.SESSION)
            return
        }
        locked = false
        var changed = false
        var identity = false
        for (cookie in cookies) {
            if (!upsertCookie(cookie)) continue
            changed = true
            if (cookie.name in PROTECTED_COOKIE_NAMES) identity = true
        }
        // 影视 :web 进程只初始化 UI，响应 Cookie 留在本进程内存中即可。
        // 持久化存储未就绪时也不能安排延迟写入，以免覆盖稍后恢复的主进程会话。
        if (!changed || !::fields.isInitialized) {
            DeviceProfile.skipped(DeviceProfile.Write.SET, DeviceProfile.Source.SESSION)
            return
        }
        if (identity) {
            pending?.cancel()
            pending = null
            val payload = snapshot()
            if (store(payload) && legacyCleanup != null && fields.read(JAR) == payload) finishLegacyCleanup()
        } else if (pending == null) {
            val owner = generation
            pending = scope.launch {
                delay(1_000)
                synchronized(this@CookieManager) {
                    if (owner == generation && pending === coroutineContext[Job]) {
                        pending = null
                        store(snapshot())
                    }
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        removeExpiredCookies()
        val resultCookies = mutableListOf<Cookie>()
        val domain = url.host

        cookieCache.forEach { (cookieDomain, domainCookies) ->
            if (domain == cookieDomain || domain.endsWith(".$cookieDomain")) {
                resultCookies.addAll(domainCookies.filter { it.matches(url) && isCookieActive(it) })
            }
        }

        return resultCookies
            .distinctBy { "${it.name}|${it.domain}|${it.path}" }
            .sortedWith(compareByDescending { it.name == "SESSDATA" })
    }
    
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        synchronized(this) {
            if (requestGeneration.get()?.let { it != generation } == true) return
            saveCookieObjects(cookies)
        }
    }
    
    fun getCsrfToken(): String {
        return findCookie("bili_jct")?.value.orEmpty()
    }

    fun hasSessionCookie(): Boolean {
        return findCookie("SESSDATA") != null
    }

    fun getCookieValue(name: String): String? {
        return findCookie(name)?.value
    }

    fun getCookie(name: String): Cookie? {
        return findCookie(name)
    }

    fun getCookieHeaderFor(url: String): String? {
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        val cookies = loadForRequest(httpUrl)
        if (cookies.isEmpty()) return null
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized internal fun replaceLogin(cookies: List<Cookie>) {
        val deviceCookies = activeCookies().filter { it.name !in PROTECTED_COOKIE_NAMES }
        clearCookies()
        saveCookieObjects(deviceCookies + cookies)
    }

    @Synchronized fun clearCookies() {
        generation++
        recovery?.cancel()
        recovery = null
        pending?.cancel()
        pending = null
        locked = false
        com.mytvb.network.session.RequestSessionScope.invalidate()
        cookieCache.clear()
        if (::fields.isInitialized) {
            DeviceProfile.requested(DeviceProfile.Source.SESSION, DeviceProfile.Write.REMOVE)
            val cleared = DeviceProfile.measureWrite(DeviceProfile.Write.REMOVE, DeviceProfile.Source.SESSION) {
                fields.save(JAR, mapOf(JAR to null), mapOf(MIGRATED to 1L))
            }
            if (cleared) finishLegacyCleanup()
        }
        // WebView 已独立到 :web 进程、数据目录独立，CCTV 站点 cookie 不随 B 站登出清除（避免主进程触发 webkit 加载）
    }

    @Synchronized fun syncFromWebView() {
        val changes = mutableListOf<Cookie>()
        knownCookieUrls.forEach { targetUrl ->
            val rawCookies = runCatching {
                webCookieManager.getCookie(targetUrl)
            }.getOrNull().orEmpty()
            if (rawCookies.isBlank()) {
                return@forEach
            }
            val host = targetUrl.toHttpUrlOrNull()?.host ?: return@forEach
            rawCookies.split(';')
                .map { it.trim() }
                .filter { it.isNotBlank() && it.contains('=') }
                .forEach { cookiePair ->
                    val parsed = parseWebViewCookie(host, cookiePair) ?: return@forEach
                    if (parsed.name in PROTECTED_COOKIE_NAMES) return@forEach
                    changes += parsed
                }
        }
        saveCookieObjects(changes)
    }
    
    private fun parseCookie(cookieString: String): Cookie? {
        return try {
            val parts = cookieString.split(";").map { it.trim() }
            if (parts.isEmpty()) return null

            val nameValue = parts[0].split("=", limit = 2)
            if (nameValue.size != 2) return null

            val builder = Cookie.Builder()
                .name(nameValue[0])
                .value(nameValue[1])
            
            parts.drop(1).forEach { part ->
                when {
                    part.startsWith("domain=", ignoreCase = true) -> {
                        builder.domain(normalizeDomain(part.substring(7)))
                    }
                    part.startsWith("path=", ignoreCase = true) -> {
                        builder.path(part.substring(5))
                    }
                    part.equals("httpOnly", ignoreCase = true) -> builder.httpOnly()
                    part.equals("hostOnly", ignoreCase = true) -> builder.hostOnlyDomain(
                        parts.first { it.startsWith("domain=") }.substringAfter('=')
                    )
                    part.equals("secure", ignoreCase = true) -> {
                        builder.secure()
                    }
                    part.startsWith("max-age=", ignoreCase = true) -> {
                        builder.expiresAt(parseMaxAge(part.substring(8)))
                    }
                    part.startsWith("expires=", ignoreCase = true) -> {
                        builder.expiresAt(parseExpires(part.substring(8)))
                    }
                }
            }
            
            builder.build()
        } catch (e: Exception) {
            null
        }
    }
    
    private fun parseExpires(expiresStr: String): Long {
        return try {
            if (expiresStr.toLongOrNull() != null) {
                expiresStr.toLong()
            } else {
                System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000
            }
        } catch (e: Exception) {
            System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000
        }
    }

    private fun parseMaxAge(maxAgeStr: String): Long {
        val seconds = maxAgeStr.toLongOrNull()
            ?: return System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000
        return if (seconds <= 0L) {
            0L
        } else {
            System.currentTimeMillis() + seconds * 1000L
        }
    }
    
    private fun encodeCookie(cookie: Cookie): String {
        val sb = StringBuilder()
        sb.append(cookie.name).append("=").append(cookie.value)
        sb.append("; domain=").append(normalizeDomain(cookie.domain))
        sb.append("; path=").append(cookie.path)
        if (cookie.httpOnly) sb.append("; httpOnly")
        if (cookie.hostOnly) sb.append("; hostOnly")
        if (cookie.secure) sb.append("; secure")
        if (cookie.persistent) {
            sb.append("; expires=").append(cookie.expiresAt)
        }
        return sb.toString()
    }

    private fun normalizeDomain(domain: String): String {
        return domain.trim().removePrefix(".")
    }

    private fun parseWebViewCookie(host: String, cookiePair: String): Cookie? {
        val nameValue = cookiePair.split("=", limit = 2)
        if (nameValue.size != 2) {
            return null
        }
        return runCatching {
            Cookie.Builder()
                .name(nameValue[0].trim())
                .value(nameValue[1].trim())
                .domain(normalizeDomain(host))
                .path("/")
                .expiresAt(Long.MAX_VALUE)
                .build()
        }.getOrNull()
    }

    private fun findCookie(name: String): Cookie? {
        removeExpiredCookies()
        return cookieCache.values
            .asSequence()
            .flatten()
            .firstOrNull { it.name == name && isCookieActive(it) }
    }

    private fun upsertCookie(cookie: Cookie): Boolean {
        val domain = normalizeDomain(cookie.domain)
        if (domain.isBlank() || isProtectedCookieBeingCleared(cookie)) return false
        val cookies = cookieCache.getOrPut(domain) { CopyOnWriteArrayList() }
        val existingIndex = cookies.indexOfFirst {
            it.name == cookie.name && it.path == cookie.path
        }
        if (!isCookieActive(cookie)) {
            if (existingIndex >= 0) {
                cookies.removeAt(existingIndex)
            }
            if (cookies.isEmpty()) {
                cookieCache.remove(domain)
            }
            return existingIndex >= 0
        }
        if (existingIndex >= 0 && cookies[existingIndex] == cookie) return false
        if (cookie.name == "SESSDATA" &&
            (existingIndex < 0 || cookies[existingIndex].value != cookie.value)
        ) {
            generation++
            com.mytvb.network.session.RequestSessionScope.invalidate()
        }
        if (existingIndex >= 0) {
            cookies[existingIndex] = cookie
        } else {
            cookies.add(cookie)
        }
        return true
    }

    private fun isProtectedCookieBeingCleared(cookie: Cookie): Boolean {
        if (cookie.name !in PROTECTED_COOKIE_NAMES) return false
        if (isCookieActive(cookie)) return false
        val existing = findCookie(cookie.name)
        return existing != null && isCookieActive(existing)
    }

    private fun activeCookies() = cookieCache.values.flatten().filter(::isCookieActive).toSet()

    private fun snapshot(): String = JSONArray(activeCookies().map(::encodeCookie)).toString()

    private fun store(payload: String) = DeviceProfile.measureWrite(DeviceProfile.Write.SET, DeviceProfile.Source.SESSION) {
        fields.save(JAR, mapOf(JAR to payload), mapOf(MIGRATED to 1L))
    }

    @Synchronized private fun removeExpiredCookies() {
        val now = System.currentTimeMillis()
        if (now - lastCookieCleanupTime < COOKIE_CLEANUP_INTERVAL_MS) return
        lastCookieCleanupTime = now
        val emptyDomains = mutableListOf<String>()
        cookieCache.forEach { (domain, cookies) ->
            cookies.removeAll { !isCookieActive(it) }
            if (cookies.isEmpty()) {
                emptyDomains += domain
            }
        }
        emptyDomains.forEach(cookieCache::remove)
    }

    private fun isCookieActive(cookie: Cookie): Boolean {
        return cookie.value.isNotBlank() && cookie.expiresAt > System.currentTimeMillis()
    }

    private val knownCookieUrls = listOf(
        "https://www.bilibili.com/",
        "https://api.bilibili.com/",
        "https://passport.bilibili.com/",
        "https://live.bilibili.com/"
    )
}
