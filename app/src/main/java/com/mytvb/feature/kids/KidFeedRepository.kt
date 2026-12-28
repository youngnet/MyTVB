package com.mytvb.feature.kids

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import com.google.gson.JsonObject
import com.mytvb.core.common.content.ContentFilter
import com.mytvb.core.common.content.TeenModeTimer
import com.mytvb.R
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.media.VideoCodecSupport
import com.mytvb.feature.kids.KidFeed.number
import com.mytvb.feature.player.VideoPlayerStreamResolver
import com.mytvb.feature.player.VideoPlayerUrlUtils
import com.mytvb.model.player.DashVideo
import com.mytvb.model.player.PlayInfoModel
import com.mytvb.model.player.VideoSnapshotData
import com.mytvb.model.video.quality.VideoCodecEnum
import com.mytvb.model.video.quality.VideoQuality
import com.mytvb.network.NetworkManager
import com.mytvb.network.security.AppSignUtils
import com.mytvb.network.session.RequestSessionScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 单页面、单会话内存列表。不读普通首页缓存，不接入普通播放队列。 */
internal class KidFeedRepository(private val context: Context, private val daily: KidDailyTimer) {
    private val session = RequestSessionScope.capture()
    private val api get() = NetworkManager.apiService
    private var region: KidRegion? = null
    private var episodes = emptyList<KidEpisode>()
    private val mainShelf = KidShelf()
    private val linkedShelf = KidShelf()
    private val shelf get() = if (link == null) mainShelf else linkedShelf
    private val recent = mutableListOf<Pair<Long, KidCard>>()
    var sections = emptyList<KidSection>()
        private set
    var link: KidLink? = null
        private set
    val cards get() = shelf.cards

    fun isCurrent() = KidMode.active(context) && RequestSessionScope.isCurrent(session)

    suspend fun regions(): List<KidRegion> {
        check(isCurrent())
        val result = KidCatalog.regions(tv("region", mapOf("top_speed" to "0"), api::getKidRegions))
        check(isCurrent() && result.isNotEmpty())
        return result
    }

    fun select(value: KidRegion?) {
        closeLink()
        sections = emptyList()
        region = value
        episodes = emptyList()
        shelf.update(1, emptyList())
    }

    fun openLink(value: KidLink) {
        require(sections.any { value in it.entries })
        closeLink()
        link = value
    }

    fun closeLink() {
        link = null
        episodes = emptyList()
        linkedShelf.update(1, emptyList())
    }

    fun record(card: KidCard, episode: KidEpisode?) {
        val id = region?.id ?: return
        if (!canPlay(card)) return
        val watched = card.copy(playlistEpisode = episode?.id ?: card.playlistEpisode)
        recent.removeAll { it.first == id && it.second == watched }
        recent.add(0, id to watched)
        if (recent.size > 30) recent.removeAt(recent.lastIndex)
    }

    class LoginRequired : IllegalStateException()
    class Restricted : IllegalStateException()

    suspend fun load(replace: Boolean): Int {
        val tab = checkNotNull(region)
        val target = link
        require(replace || tab.paged || target?.target == KidTarget.INDEX)
        val valid = { isCurrent() && tab == region && target == link }
        if (target == null && tab.source in setOf(KidSource.FEATURED, KidSource.TOPIC)) {
            val rows = withContext(Dispatchers.IO) {
                val response = tv("modules", mapOf("page_id" to tab.id.toString()), api::getKidModules)
                KidCatalog.sections(response, tab).mapNotNull { row ->
                    val kept = row.entries.filterNot { it is KidCard && blocked(it) }
                    if (kept.isEmpty()) null else row.copy(entries = kept)
                }
            }
            check(valid())
            sections = rows
            return shelf.update(1, rows.flatMap { it.entries.filterIsInstance<KidCard>() })
        }
        return shelf.load(replace, valid) fetch@{ firstLoad, displayId ->
            if (target?.target == KidTarget.RECENT) {
                return@fetch recent.filter { it.first == tab.id }.map { it.second }.filterNot(::blocked)
            }
            withContext(Dispatchers.IO) {
                val cards = if (target != null) {
                    val response = when (target.target) {
                        KidTarget.INDEX -> tv("index", buildMap {
                            put("category", "-2")
                            put("pn", displayId.toString())
                            if (target.id > 0) put("search_params", """{"style_id":"${target.id}"}""")
                        }, api::getKidIndex)
                        KidTarget.TOPIC -> tv("topic", mapOf(
                            "topic_id" to target.id.toString(), "fourk" to "0"
                        ), api::getKidTopic)
                        KidTarget.RECENT -> error("Local history")
                    }
                    KidCatalog.linkedCards(response, target)
                } else when (tab.source) {
                    KidSource.DISCOVER -> KidFeed.parse(tv("feed_kid", mapOf(
                        "first_load" to firstLoad.toString(), "display_id" to displayId.toString()
                    ), api::getKidFeed))
                    KidSource.PLAYLIST -> loadPlaylist(displayId)
                    else -> error("Unknown TV region")
                }
                val accepted = cards.filterNot(::blocked)
                if (tab.source == KidSource.PLAYLIST) AppLog.i("KidPlaylist", "parsed=${cards.size} kept=${accepted.size}")
                AppLog.i("KidFeed", "region=${tab.id} page=$displayId accepted=${accepted.size}")
                accepted
            }
        }
    }

    private suspend fun loadPlaylist(page: Int): List<KidCard> {
        val result = tv("playlist", mapOf(
            "fid" to "1", "login_guide_type" to "1", "pn" to page.toString()
        ), api::getKidPlaylist, requireLogin = true)
        if (result.number("code") == -101L) throw LoginRequired()
        return KidCatalog.playlist(result)
    }

    // TV 只向固定的少儿接口发送当前 MyTVB 账号的参数。网页播放、封面和媒体地址不附加 TV 凭据。
    private suspend fun tv(
        name: String,
        fields: Map<String, String>,
        request: suspend (Map<String, String>) -> JsonObject,
        requireLogin: Boolean = false
    ): JsonObject {
        check(isCurrent())
        val loggedIn = NetworkManager.isLoggedIn() && NetworkManager.currentMid() != null
        val key = if (loggedIn) NetworkManager.getAppAccessToken() else ""
        if (requireLogin && key.isBlank()) throw LoginRequired()
        val params = kidTvParams(fields, key)
        check(isCurrent())
        val result = request(params)
        check(isCurrent())
        AppLog.i("KidFeed", "tv=$name signed=${key.isNotBlank()} code=${result.number("code")}")
        return result
    }

    suspend fun episodes(card: KidCard): List<KidEpisode> {
        check(card.seasonId > 0 && canPlay(card))
        val tv = tv("episodes", mapOf("season_id" to card.seasonId.toString()), api::getKidEpisodes)
        check(canPlay(card))
        val web = api.getVideoEpisodes(card.seasonId, null)
        check(web.isSuccess && canPlay(card))
        episodes = KidCatalog.episodes(card.seasonId, tv, checkNotNull(web.result))
            .filter { card.playlistEpisode == 0L || it.id == card.playlistEpisode }
        return episodes
    }

    private fun blocked(card: KidCard) = ContentFilter.isVideoBlocked(
        context, typeName = card.category, title = card.title, desc = card.description,
        authorName = card.author, aid = card.aid, coverUrl = card.cover
    )

    fun canPlay(card: KidCard) =
        isCurrent() && daily.allowsPlayback() && shelf.contains(card) && !blocked(card) && !TeenModeTimer.isResting()

    /** 只为本次已通过少儿校验的正片请求快进缩略图，不查询普通视频详情或推荐。 */
    suspend fun seekPreview(card: KidCard, episode: KidEpisode?): VideoSnapshotData? {
        if (!canPlay(card)) return null
        if (card.seasonId > 0) {
            if (episode == null || episode.seasonId != card.seasonId || episode !in episodes) return null
        } else if (episode != null) return null
        val aid = episode?.aid ?: card.aid
        val cid = episode?.cid ?: card.cid
        if (aid <= 0 || cid <= 0) return null
        val response = api.getVideoSnapshot(aid = aid, bvid = null, cid = cid)
        return response.data.takeIf { response.isSuccess && canPlay(card) }
    }

    /** 正片和静音预览共用一个时钟，原有定时休息仍只按播放时间计算。 */
    fun playingChanged(playing: Boolean) {
        daily.playingChanged(playing)
        if (playing) TeenModeTimer.onPlayStart() else TeenModeTimer.onPlayStop()
    }

    @OptIn(UnstableApi::class)
    suspend fun mediaSource(card: KidCard, episode: KidEpisode?): MediaSource {
        val info = playInfo(card, episode, 64, fourk = 0)
        val quality = info.dash?.video.orEmpty().filter { it.id <= 64 && it.codecId == VideoCodecEnum.AVC.id }
            .maxOfOrNull { it.id } ?: info.quality
        return checkNotNull(resolver().buildMediaSource(info, quality, null, VideoCodecEnum.AVC)).mediaSource
    }

    @OptIn(UnstableApi::class)
    suspend fun playback(card: KidCard, episode: KidEpisode?, preferred: Int?): KidStreams {
        val info = playInfo(card, episode, preferred ?: 80, fourk = 1)
        val available = withContext(Dispatchers.Default) {
            kidPlayableInfo(info) { track ->
                VideoCodecSupport.isVideoTrackDecodable(
                    context, track.realMimeType, track.codecs, track.width, track.height,
                    track.realFrameRate.toFloatOrNull() ?: 0f
                )
            }
        }
        check(canPlay(card))
        return KidStreams(available, resolver())
    }

    private suspend fun playInfo(card: KidCard, episode: KidEpisode?, qn: Int, fourk: Int): PlayInfoModel {
        check(canPlay(card))
        val info = if (card.seasonId > 0) {
            check(episode != null && episode.seasonId == card.seasonId && episode in episodes)
            val params = mapOf(
                "season_id" to card.seasonId.toString(), "ep_id" to episode.id.toString(),
                "cid" to episode.cid.toString(), "qn" to qn.toString(), "fnval" to "4048",
                "fnver" to "0", "fourk" to fourk.toString()
            )
            val response = api.getVideoPlayPgcInfo(params)
            val pgc = response.result
            if (!response.isSuccess || pgc?.playCheck?.playDetail !in setOf("PLAY_WHOLE", "PLAY_OK")) {
                throw Restricted()
            }
            checkNotNull(pgc?.videoInfo)
        } else {
            check(episode == null && card.aid > 0 && card.cid > 0)
            val response = api.getVideoPlayInfo(card.aid, null, card.cid, qn = qn, fourk = fourk)
            check(response.isSuccess)
            checkNotNull(response.data)
        }
        check(canPlay(card))
        return info
    }

    @OptIn(UnstableApi::class)
    private fun resolver(): VideoPlayerStreamResolver {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(NetworkManager.getCurrentUserAgent())
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.bilibili.com/"))
        return VideoPlayerStreamResolver(http, VideoPlayerUrlUtils::normalizeUrl)
    }
}

/** 仅列出这次授权响应中有地址、可解码的清晰度。accept_quality 可能包含未获授权的档位。 */
internal fun kidPlayableInfo(info: PlayInfoModel, decodable: (DashVideo) -> Boolean): PlayInfoModel {
    val dash = info.dash ?: return info
    val videos = dash.video.orEmpty().filter { track ->
        track.id > 0 && (track.realBaseUrl.isNotBlank() || track.realBackupUrl.orEmpty().any { it.isNotBlank() }) &&
            decodable(track)
    }
    return info.copy(dash = dash.copy(video = videos))
}

internal fun List<VideoQuality>.kidInitialQuality(preferred: Int?): VideoQuality {
    if (preferred == null) return first()
    return filter { it.id <= preferred }.maxByOrNull { it.id } ?: minBy { it.id }
}

@OptIn(UnstableApi::class)
internal class KidStreams(
    private val info: PlayInfoModel,
    private val resolver: VideoPlayerStreamResolver
) {
    val qualities = resolver.buildQualityList(info).ifEmpty {
        // 老视频可能只返回一条分段直链，缺少清晰度编号时标为自动。
        check(info.dash?.video.isNullOrEmpty() && info.durl.orEmpty().any { it.url.isNotBlank() })
        listOf(if (info.quality > 0) VideoQuality.fromId(info.quality)
            else VideoQuality(0, "Auto", nameRes = R.string.cctv_quality_auto))
    }

    fun source(quality: VideoQuality): MediaSource {
        require(quality in qualities)
        return checkNotNull(resolver.buildMediaSource(info, quality.id, null, VideoCodecEnum.AVC)).mediaSource
    }
}

/** 先组装完整查询参数再签名，确保模式、分页和筛选条件与实际发送的一致。 */
internal fun kidTvParams(fields: Map<String, String>, key: String): Map<String, String> {
    val params = buildMap {
        putAll(fields)
        put("teenager_mode", "5")
        put("build", "108900")
        if (key.isNotBlank()) {
            put("appkey", AppSignUtils.TV_APP_KEY)
            put("access_key", key)
            put("ts", AppSignUtils.getTimestamp().toString())
        }
    }
    return if (key.isBlank()) params else AppSignUtils.signForTvLogin(params)
}

internal class KidShelf {
    private val items = mutableListOf<KidCard>()
    val cards: List<KidCard> get() = items
    var nextDisplayId = 1
        private set

    suspend fun load(
        replace: Boolean,
        isCurrent: () -> Boolean,
        request: suspend (firstLoad: Int, displayId: Int) -> List<KidCard>
    ): Int {
        check(isCurrent())
        val displayId = if (replace) 1 else nextDisplayId
        val incoming = request(if (replace) 1 else 0, displayId)
        check(isCurrent())
        return update(displayId, incoming)
    }

    fun update(displayId: Int, incoming: List<KidCard>): Int {
        require(displayId == 1 || displayId == nextDisplayId)
        if (displayId == 1) items.clear()
        val start = items.size
        fun key(card: KidCard) = Triple(card.seasonId, card.aid, card.playlistEpisode.takeIf { it > 0 } ?: card.cid)
        val seen = items.mapTo(mutableSetOf(), ::key)
        items.addAll(incoming.filter { seen.add(key(it)) })
        nextDisplayId = displayId + 1
        return items.size - start
    }

    fun contains(card: KidCard) = card in items
}
