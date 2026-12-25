package com.mytvb.feature.kids

import com.google.gson.JsonObject

internal data class KidCard(
    val aid: Long,
    val cid: Long,
    val title: String,
    val cover: String,
    val author: String,
    val category: String,
    val description: String,
    val seconds: Long,
    val seasonId: Long = 0,
    val badge: String = "",
    val section: String = "",
    val playlistEpisode: Long = 0,
    val startEpisode: Long = 0
) : KidEntry

/** 只识别 feed_kid 实测的普通视频卡片。child_hit_bit 未公开，不能据其推断具体年龄分级。 */
internal object KidFeed {
    internal fun JsonObject.number(key: String) = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
        ?.asString?.toLongOrNull()

    private fun JsonObject.isFalse(key: String) = get(key)?.let {
        it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && !it.asBoolean
    } == true

    internal fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString?.trim().orEmpty()

    fun parse(response: JsonObject): List<KidCard> {
        check(response.number("code") == 0L) { "feed_kid code=${response.number("code")}" }
        val items = checkNotNull(response.getAsJsonObject("data")?.getAsJsonArray("items"))
        return items.mapNotNull { item ->
            runCatching { parseCard(item.asJsonObject) }.getOrNull()
        }.distinctBy { it.aid to it.cid }
    }

    internal fun parseCard(item: JsonObject): KidCard? {
        if (item.number("card_type") != 1L || item.number("card_from") != 0L ||
            item.number("is_insert_card") != 0L || item.has("ad_info") ||
            (item.number("child_hit_bit") ?: 0L) <= 0L
        ) return null
        val aid = item.number("card_id")?.takeIf { it > 0 } ?: return null
        val title = item.text("title").ifBlank { return null }
        val clip = item.getAsJsonObject("auto_play")?.getAsJsonArray("cid_list")
            ?.firstOrNull()?.asJsonObject ?: return null
        val cid = clip.number("video_id")?.takeIf { it > 0 } ?: return null
        val args = clip.getAsJsonObject("playurl_args") ?: return null
        if (args.number("playurl_type") != 1L || args.number("object_id") != aid ||
            args.number("cid") != cid || clip.text("from") != "vupload" ||
            !clip.isFalse("paid") || !clip.isFalse("need_login")
        ) return null
        return KidCard(
            aid, cid, title, item.text("horizontal_url"),
            item.getAsJsonObject("uploader")?.text("up_name").orEmpty(),
            item.getAsJsonObject("catalog")?.text("catalog_name").orEmpty(),
            item.text("desc"), clip.number("duration") ?: 0
        )
    }
}
