package com.mytvb.feature.kids

import com.google.gson.JsonParser
import com.mytvb.network.api.ApiService
import kotlinx.coroutines.test.runTest
import retrofit2.http.GET
import retrofit2.http.QueryMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidFeedTest {
    private val card = """
        {
          "card_type":1, "card_from":0, "card_id":115926267595254,
          "child_hit_bit":6, "is_insert_card":0, "title":"故事",
          "horizontal_url":"https://i0.hdslb.com/example.jpg",
          "uploader":{"up_name":"作者"}, "catalog":{"catalog_name":"亲子"},
          "auto_play":{"cid_list":[{
            "video_id":35501572789, "duration":119, "from":"vupload",
            "paid":false, "need_login":false,
            "playurl_args":{"playurl_type":1, "object_id":115926267595254, "cid":35501572789}
          }]}
        }
    """.trimIndent()

    private fun parse(items: String) = KidFeed.parse(
        JsonParser.parseString("""{"code":0,"data":{"items":[$items]}}""").asJsonObject
    )

    @Test fun readsTvFieldsAndKeepsLongIds() {
        val item = parse(card).single()
        assertEquals(115926267595254L, item.aid)
        assertEquals(35501572789L, item.cid)
        assertEquals(119L, item.seconds)
        assertEquals("故事", item.title)
        assertEquals("作者", item.author)
        assertEquals("亲子", item.category)
    }

    @Test fun rejectsWrongIdentityAndUnknownCardTypes() {
        for ((field, replacement) in listOf(
            "card_type" to 2, "card_from" to 1, "child_hit_bit" to 0, "is_insert_card" to 1,
            "playurl_type" to 3, "object_id" to 90, "cid" to 99, "video_id" to -1
        )) {
            val altered = card.replace(Regex(""""$field":[0-9]+"""), """"$field":$replacement""")
            assertTrue(field, parse(altered).isEmpty())
        }
        assertTrue(parse(card.replace("false", "true")).isEmpty())
        assertTrue(parse(card.replace("child_hit_bit", "unknown")).isEmpty())
    }

    @Test fun malformedOrOrdinaryCardsDoNotReplaceValidItems() {
        assertEquals(1, parse("""null,{},{"goto":"av","aid":1,"cid":2},$card,$card""").size)
        assertTrue(parse("").isEmpty())
    }

    @Test fun unsuccessfulAndUnknownEnvelopesFailClosed() {
        for (response in listOf(
            """{"code":-101,"data":{"items":[$card]}}""",
            """{"data":{"items":[$card]}}""",
            """{"code":0,"data":{"item":[$card]}}"""
        )) {
            assertTrue(runCatching { KidFeed.parse(JsonParser.parseString(response).asJsonObject) }.isFailure)
        }
    }

    @Test fun kidEndpointsAcceptTheCompleteSignedQueryOnlyOnFixedTvPaths() {
        val paths = mapOf(
            "getKidRegions" to "region", "getKidModules" to "modpage_v2",
            "getKidPlaylist" to "favorites/kid/list", "getKidEpisodes" to "pgc/video_items",
            "getKidIndex" to "index/v2/pgc", "getKidTopic" to "topic/v2/show", "getKidFeed" to "card/feed_kid"
        )
        for ((name, path) in paths) {
            val method = ApiService::class.java.methods.single { it.name == name }
            assertEquals("x/tv/$path", method.getAnnotation(GET::class.java)?.value)
            assertTrue(method.parameterAnnotations.first().single() is QueryMap)
        }
    }

    @Test fun signedAndGuestQueriesPreserveTheKidsModeAndFilters() {
        val fields = mapOf("teenager_mode" to "1", "category" to "-2", "pn" to "2",
            "search_params" to """{"style_id":"5"}""")
        val guest = kidTvParams(fields, "")
        assertEquals(fields + mapOf("teenager_mode" to "5", "build" to "108900"), guest)
        val signed = kidTvParams(fields, "unit-test-token")
        guest.forEach { (key, value) -> assertEquals(value, signed[key]) }
        assertEquals("unit-test-token", signed["access_key"])
        assertTrue(listOf("sign", "ts", "appkey").all { !signed[it].isNullOrBlank() })
        assertEquals(guest, kidTvParams(fields, ""))
    }

    @Test fun rowWidthsAreIndependentOfPreviousTilesAndScreenDensity() {
        for (viewport in listOf(1824, 912, 3648, 1824)) {
            assertEquals(viewport / 2, kidCellWidth(viewport, KidStyle.BANNER, true, false))
            assertEquals(viewport, kidCellWidth(viewport, KidStyle.BANNER, true, true))
            val width = kidCellWidth(viewport, KidStyle.PORTRAIT, false, false)
            assertEquals(6, viewport / width)
            assertEquals(3, viewport / kidCellWidth(viewport, KidStyle.PORTRAIT, false, true))
            assertTrue(kidCellWidth(viewport, KidStyle.PROGRAM, false, false) > width)
        }
    }

    @Test fun resetsPagingOnRefresh() = runTest {
        val calls = mutableListOf<Pair<Int, Int>>()
        val shelf = KidShelf()
        for (replace in listOf(true, false, false, true)) {
            shelf.load(replace, { true }) { first, display ->
                calls += first to display
                parse(card)
            }
        }
        assertEquals(listOf(1 to 1, 0 to 2, 0 to 3, 1 to 1), calls)
    }

    @Test fun expiredSessionAndLateResponsesNeverPopulateShelf() = runTest {
        val shelf = KidShelf()
        var current = true
        var requests = 0
        repeat(2) {
            val result = runCatching {
                shelf.load(true, { current }) { _, _ ->
                    requests++
                    current = false
                    parse(card)
                }
            }
            assertTrue(result.isFailure)
            assertTrue(shelf.cards.isEmpty())
        }
        assertEquals(1, requests)
    }

    @Test fun failedRequestNeverAdvancesOrRetriesWithAnotherSource() = runTest {
        val shelf = KidShelf()
        var calls = 0
        val result = runCatching {
            shelf.load(true, { true }) { _, _ ->
                calls++
                throw java.io.IOException("offline")
            }
        }
        assertTrue(result.isFailure)
        assertEquals(1, calls)
        assertEquals(1, shelf.nextDisplayId)
        assertTrue(shelf.cards.isEmpty())
    }

    @Test fun shelfOnlyAllowsCurrentPartsAndDeduplicatesPages() {
        val first = parse(card).single()
        val other = first.copy(cid = first.cid + 1)
        val shelf = KidShelf()
        assertFalse(shelf.contains(first))
        assertEquals(1, shelf.update(1, listOf(first)))
        assertFalse(shelf.contains(other))
        assertEquals(2, shelf.nextDisplayId)
        assertEquals(1, shelf.update(2, listOf(first, other)))
        assertTrue(shelf.contains(other))
        assertEquals(0, shelf.update(3, listOf(first)))
        assertEquals(0, shelf.update(1, emptyList()))
        assertFalse(shelf.contains(first))
        assertFalse(shelf.contains(other))
    }
}
