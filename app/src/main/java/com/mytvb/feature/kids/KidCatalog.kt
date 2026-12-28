package com.mytvb.feature.kids

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mytvb.feature.kids.KidFeed.number
import com.mytvb.feature.kids.KidFeed.text
import com.mytvb.model.series.EpisodesDetailModel

internal enum class KidSource { PLAYLIST, FEATURED, DISCOVER, TOPIC, UNKNOWN }

internal data class KidRegion(val id: Long, val name: String, val source: KidSource) {
    val paged get() = source == KidSource.DISCOVER || source == KidSource.PLAYLIST
}

internal data class KidEpisode(
    val seasonId: Long,
    val id: Long,
    val cid: Long,
    val title: String,
    val aid: Long = 0L,
    val cover: String = "",
    val seconds: Long = 0L
)

internal enum class KidStyle { BANNER, SHORTCUT, RANK, PORTRAIT, PROGRAM, SPECIAL }
internal enum class KidTarget { INDEX, TOPIC, RECENT }
internal sealed interface KidEntry
internal data class KidLink(
    val target: KidTarget, val title: String, val id: Long = 0, val image: String = "", val color: String = ""
) : KidEntry
internal data class KidSection(val style: KidStyle, val title: String, val entries: List<KidEntry>)

internal object KidCatalog {
    private fun data(response: JsonObject): JsonElement {
        check(response.number("code") == 0L) { "TV code=${response.number("code")}" }
        return checkNotNull(response.get("data"))
    }

    private fun JsonElement.objects() = asJsonArray.asSequence().filter { it.isJsonObject }.map { it.asJsonObject }

    fun regions(response: JsonObject): List<KidRegion> = data(response).objects().mapNotNull { row ->
        val id = row.number("id")?.takeIf { it > 0 } ?: return@mapNotNull null
        val name = row.text("name").ifBlank { return@mapNotNull null }
        val source = when (row.number("type")) {
            28L -> KidSource.PLAYLIST
            25L -> KidSource.FEATURED
            24L -> KidSource.DISCOVER
            29L -> KidSource.TOPIC
            else -> KidSource.UNKNOWN
        }
        KidRegion(id, name, source)
    }.distinctBy { it.id }.toList()

    // 初次展示全部；有明确配置后，新分区只出现在管理列表，需家长勾选。
    fun visible(all: List<KidRegion>, selected: Set<String>): List<KidRegion> =
        if (selected.isEmpty()) all else all.filter { it.id.toString() in selected }

    // 每个模块保留自己的顺序和重复出现的节目，只有播放列表按 seasonId 去重。
    fun sections(response: JsonObject, region: KidRegion): List<KidSection> {
        require(region.source == KidSource.TOPIC || region.source == KidSource.FEATURED)
        return data(response).objects().filter { it.number("page_id") == region.id }
            .sortedBy { it.number("order") ?: Long.MAX_VALUE }
            .mapNotNull { module ->
                val style = when (module.number("type")) {
                    10L -> KidStyle.BANNER
                    54L -> KidStyle.SHORTCUT
                    39L -> KidStyle.RANK
                    53L -> KidStyle.PORTRAIT
                    55L -> KidStyle.SPECIAL
                    else -> KidStyle.PROGRAM
                }
                val title = module.text("title")
                val entries = module.get("data")?.takeIf { it.isJsonArray }?.objects().orEmpty()
                    .mapNotNull { entry(it, region, title, style) }
                    .distinctBy { if (it is KidCard) it.seasonId else it }.toList()
                if (entries.isEmpty()) null else KidSection(style, title, entries)
            }.toList()
    }

    private fun entry(item: JsonObject, region: KidRegion, section: String, style: KidStyle): KidEntry? {
        if (item.hasAd() || item.number("is_insert_card") == 1L) return null
        val title = item.text("title").ifBlank { return null }
        return when (item.number("type")) {
            19L -> if (style == KidStyle.SHORTCUT) KidLink(KidTarget.RECENT, title) else null
            80L -> {
                val pgc = item.obj("pgc_goto") ?: return null
                if (style != KidStyle.SHORTCUT || pgc.number("category") != -2L) return null
                val id = pgc.number("style_id")?.takeIf { it >= 0 } ?: return null
                KidLink(KidTarget.INDEX, title, id)
            }
            81L -> {
                val topic = item.obj("topic") ?: return null
                val id = topic.number("id")?.takeIf { it > 0 } ?: return null
                KidLink(KidTarget.TOPIC, title, id, topic.text("head_img").ifBlank { item.text("cover") },
                    item.text("color"))
            }
            18L, 82L -> {
                val id = item.number("season_id")?.takeIf { it > 0 } ?: return null
                KidCard(0, 0, title, item.text("cover"), "", region.name, item.text("desc"), 0,
                    id, item.obj("cornermark")?.text("title").orEmpty(), section)
            }
            else -> null
        }
    }

    private fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    fun linkedCards(response: JsonObject, link: KidLink): List<KidCard> {
        val content = data(response).asJsonObject
        val items = when (link.target) {
            KidTarget.TOPIC -> {
                check(content.number("id") == link.id)
                content.get("groups").objects().flatMap { group ->
                    group.get("items")?.takeIf { it.isJsonArray }?.objects().orEmpty()
                }
            }
            KidTarget.INDEX -> content.get("result").objects()
            KidTarget.RECENT -> error("Recent items are local")
        }
        return items.mapNotNull { item ->
            if (item.hasAd() || item.number("is_insert_card") == 1L) return@mapNotNull null
            if (item.number("card_type") == 1L) return@mapNotNull runCatching { KidFeed.parseCard(item) }.getOrNull()
            if (item.number("card_type") !in listOf(2L, 5L)) return@mapNotNull null
            val id = item.number("card_id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = item.text("title").ifBlank { return@mapNotNull null }
            KidCard(0, 0, title, item.text("horizontal_url"), "", link.title, item.text("desc"), 0,
                seasonId = id, section = item.text("subtitle2"))
        }.toList()
    }

    private fun JsonObject.hasAd() = has("ad_info") && !get("ad_info").isJsonNull

    fun playlist(response: JsonObject): List<KidCard> {
        val result = data(response).asJsonObject
        if (result.get("playlist_created")?.toString() == "false") return emptyList()
        return checkNotNull(result.get("list")).objects().mapNotNull { item ->
            if (item.hasAd() || item.has("is_insert_card") && item.number("is_insert_card") != 0L) return@mapNotNull null
            val id = item.number("card_id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = item.text("title").ifBlank { return@mapNotNull null }
            val clip = item.obj("auto_play")?.get("cid_list")?.takeIf { it.isJsonArray }
                ?.objects()?.firstOrNull() ?: return@mapNotNull null
            val video = clip.number("video_id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val args = clip.obj("playurl_args")
            when (item.number("card_type")) {
                1L -> {
                    // 仅限已认证的少儿片单。片单缺少 feed_kid 的标记，独立核实稿件和分 P。
                    if (item.number("card_from") != 0L || clip.text("from") != "vupload" ||
                        args?.number("object_id") != id || args.number("cid") != video ||
                        clip.get("paid")?.toString() != "false" || clip.get("need_login")?.toString() != "false"
                    ) return@mapNotNull null
                    KidCard(id, video, title, item.text("horizontal_url"), item.obj("uploader")?.text("up_name").orEmpty(),
                        item.obj("catalog")?.text("catalog_name").orEmpty(), item.text("desc"), clip.number("duration") ?: 0L)
                }
                2L, 5L -> {
                    val pin = item.obj("pgc_ext")?.number("playlist_epid")
                    // 只有明确未指定单集且片单起播集与播放参数一致时，才展开该季的已核验正片。
                    val series = pin == 0L && args?.number("object_id") == video
                    val pinned = if (series) 0L else pin?.takeIf { it > 0L } ?: video
                    KidCard(0, 0, title, item.text("horizontal_url"), "", "", item.text("desc"), 0,
                        seasonId = id, playlistEpisode = pinned, startEpisode = if (series) video else 0L)
                }
                else -> null
            }
        }.toList()
    }

    fun episodes(seasonId: Long, tv: JsonObject, web: EpisodesDetailModel): List<KidEpisode> {
        require(seasonId > 0 && web.seasonId == seasonId)
        // TV video_items 的 cid 对应网页 ep_id。只取两边剧集 ID 和稿件 ID 同时匹配的正片。
        val byEpisode = web.episodes.orEmpty().filter { it.sectionType == 0 && it.cid > 0 }.associateBy { it.id }
        return data(tv).objects().mapNotNull { row ->
            val id = row.number("cid")?.takeIf { it > 0 } ?: return@mapNotNull null
            val ep = byEpisode[id]?.takeIf { it.aid > 0 && it.aid == row.number("aid") } ?: return@mapNotNull null
            val title = listOf(row.text("short_title"), row.text("title"), ep.badge)
                .filter { it.isNotBlank() }.distinct().joinToString("  ").ifBlank { ep.title }
            KidEpisode(seasonId, id, ep.cid, title, aid = ep.aid, cover = ep.cover.orEmpty(),
                seconds = ep.duration.coerceAtLeast(0L) / 1000L)
        }.distinctBy { it.id }.toList()
    }
}
