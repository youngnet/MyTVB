package com.mytvb.feature.kids

import com.google.gson.JsonParser
import com.mytvb.model.episode.EpisodeModel
import com.mytvb.model.series.EpisodesDetailModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KidCatalogTest {
    private fun response(data: String) = JsonParser.parseString("""{"code":0,"data":$data}""").asJsonObject
    private val featured = KidRegion(428, "精选", KidSource.FEATURED)

    @Test fun orderAndNamesComeFromServerAndVisibilityUsesIds() {
        val regions = KidCatalog.regions(response("""[
            {"id":448,"name":"宝贝片单","type":28},
            {"id":428,"name":"精选","type":25},
            {"id":427,"name":"发现","type":24},
            {"id":450,"name":"知识","type":29},
            {"id":513,"name":"新频道","type":29},
            {"id":513,"name":"重复","type":29},
            {"id":-1,"name":"无效","type":29}
        ]"""))
        assertEquals(listOf("宝贝片单","精选","发现","知识","新频道"), KidCatalog.visible(regions, emptySet()).map { it.name })
        val selected = setOf("450","428")
        assertEquals(listOf("精选","知识"), KidCatalog.visible(regions, selected).map { it.name })
        assertTrue(KidCatalog.visible(regions, setOf("404")).isEmpty())
        assertEquals("推荐", KidCatalog.visible(listOf(featured.copy(name = "推荐")), selected).single().name)
    }

    @Test fun moduleCardsRequireCurrentPageAndKnownProgramTypes() {
        val data = response("""[
            {"page_id":427,"data":[{"type":18,"season_id":4,"title":"跨区"}]},
            {"page_id":428,"title":"每周榜单","data":[
                {"type":82,"season_id":101,"title":"甲","cornermark":{"title":"超会员"}},
                {"type":18,"season_id":101,"title":"重复"},
                {"type":18,"season_id":102,"title":"乙","ad_info":null},
                {"type":81,"season_id":103,"title":"人物"},
                {"type":18,"season_id":104,"title":"广告","ad_info":{}}
            ]}
        ]""")
        val cards = KidCatalog.sections(data, featured).single().entries.filterIsInstance<KidCard>()
        assertEquals(listOf(101L,102L), cards.map { it.seasonId })
        assertEquals("每周榜单", cards.first().section)
        assertEquals("超会员", cards.first().badge)
        val shelf = KidShelf()
        assertEquals(2, shelf.update(1, cards))
        assertEquals(0, shelf.update(2, cards))
    }

    @Test fun orderedRowsKeepRepeatedProgramsButPlaybackShelfDeduplicatesThem() {
        val rows = KidCatalog.sections(response("""[
            {"page_id":428,"order":3,"type":39,"data":[{"type":82,"season_id":3,"title":"榜单节目"}]},
            {"page_id":428,"order":1,"type":10,"data":[{"type":18,"season_id":3,"title":"头图"}]},
            {"page_id":428,"order":2,"type":54,"data":[
                {"type":19,"title":"最近"},
                {"type":80,"title":"儿歌","pgc_goto":{"category":-2,"style_id":1}},
                {"type":80,"title":"其他","pgc_goto":{"category":1,"style_id":1}},
                {"type":80,"title":"插入","pgc_goto":{"category":-2,"style_id":5},"is_insert_card":1}
            ]},
            {"page_id":428,"order":4,"type":53,"data":[
                {"type":81,"title":"角色","topic":{"id":42,"head_img":"avatar"},"color":"#123456"}
            ]}
        ]"""), featured)
        assertEquals(listOf(KidStyle.BANNER, KidStyle.SHORTCUT, KidStyle.RANK, KidStyle.PORTRAIT), rows.map { it.style })
        assertEquals(listOf(KidLink(KidTarget.RECENT,"最近"), KidLink(KidTarget.INDEX,"儿歌",1)), rows[1].entries)
        assertEquals(KidLink(KidTarget.TOPIC,"角色",42,"avatar","#123456"), rows.last().entries.single())
        val cards = rows.flatMap { it.entries.filterIsInstance<KidCard>() }
        assertEquals(listOf("头图","榜单节目"), cards.map { it.title })
        assertEquals(1, KidShelf().update(1, cards))
    }

    @Test fun topicRequiresMatchingIdAndSkipsAdsAndUnsupportedCards() {
        val topic = KidLink(KidTarget.TOPIC,"角色",42)
        val json = response("""{"id":42,"groups":[{"items":[
            {"card_type":2,"card_id":123,"title":"节目"},
            {"card_type":2,"card_id":234,"title":"广告","ad_info":{}},
            {"card_type":99,"card_id":345,"title":"未知"}
        ]}]}""")
        assertEquals(123L, KidCatalog.linkedCards(json, topic).single().seasonId)
        assertTrue(runCatching { KidCatalog.linkedCards(json, topic.copy(id = 43)) }.isFailure)
    }

    @Test fun unknownRegionDoesNotFallBackToDiscovery() {
        val tab = KidCatalog.regions(response("""[{"id":333,"name":"其他","type":98}]""")).single()
        assertEquals(KidSource.UNKNOWN, tab.source)
        assertTrue(runCatching { KidCatalog.sections(response("[]"), tab) }.isFailure)
    }

    @Test fun episodeMustMatchTvSeriesAndEpisodeAndArchive() {
        val web = EpisodesDetailModel(seasonId = 38407, episodes = listOf(
            EpisodeModel(id = 397744, aid = 672333109, cid = 315438318,
                cover = "episode.jpg", duration = 1451000),
            EpisodeModel(id = 397745, aid = 123, cid = 456),
            EpisodeModel(id = 397746, aid = 789, cid = 789, sectionType = 1)
        ))
        val tv = response("""[
            {"cid":397744,"aid":672333109,"title":"命运的相逢"},
            {"cid":397745,"aid":999},
            {"cid":397746,"aid":789}
        ]""")
        val episode = KidCatalog.episodes(38407, tv, web).single()
        assertEquals(397744L, episode.id)
        assertEquals(315438318L, episode.cid)
        assertEquals(672333109L, episode.aid)
        assertEquals("episode.jpg", episode.cover)
        assertEquals(1451L, episode.seconds)
        assertTrue(runCatching { KidCatalog.episodes(1, tv, web) }.isFailure)
    }

    @Test fun playlistPreservesSpecificEpisodesOfSameSeason() {
        val cards = KidCatalog.playlist(response("""{"list":[
            {"card_type":2,"card_id":3,"title":"甲","auto_play":{"cid_list":[{"video_id":1}]}},
            {"card_type":5,"card_id":3,"title":"乙","auto_play":{"cid_list":[{"video_id":2}]}},
            {"card_type":2,"card_id":3,"title":"缺集数"}
        ]}"""))
        assertEquals(listOf(1L,2L), cards.map { it.playlistEpisode })
        assertEquals(2, KidShelf().update(1, cards))
    }

    @Test fun playlistSeparatesStartEpisodeFromExplicitlyPinnedEpisode() {
        val playlist = response("""{"list":[
            {"card_type":5,"card_id":7,"title":"系列","pgc_ext":{"playlist_epid":0},
             "auto_play":{"cid_list":[{"video_id":12,"playurl_args":{"object_id":12}}]}},
            {"card_type":5,"card_id":8,"title":"单集","pgc_ext":{"playlist_epid":14},
             "auto_play":{"cid_list":[{"video_id":12,"playurl_args":{"object_id":12}}]}}
        ]}""")
        val cards = KidCatalog.playlist(playlist)
        assertEquals(0L, cards[0].playlistEpisode)
        assertEquals(12L, cards[0].startEpisode)
        assertEquals(14L, cards[1].playlistEpisode)
        val episodes = listOf(11L,12L,13L).map { KidEpisode(7, it, 10, "剧集") }
        val queue = KidPlaybackQueue.forCard(cards[0], cards, episodes)
        assertEquals(1, queue.start)
        assertEquals(2, queue.autoNext(queue.start))
        assertTrue(runCatching { KidPlaybackQueue.forCard(cards[0], cards, episodes.take(1)) }.isFailure)
    }

    @Test fun signedPlaylistClipNeedsMatchingIdsAndExplicitFreePlayback() {
        val clip = """{"card_type":1,"card_from":0,"card_id":4,"title":"视频",
            "auto_play":{"cid_list":[{"video_id":12,"from":"vupload","paid":false,"need_login":false,
            "playurl_args":{"object_id":4,"cid":12}}]}}"""
        fun parse(item: String) = KidCatalog.playlist(response("""{"list":[$item]}"""))
        assertEquals(12L, parse(clip).single().cid)
        assertTrue(parse(clip.replace("\"object_id\":4", "\"object_id\":5")).isEmpty())
        assertTrue(parse(clip.replace("\"cid\":12", "\"cid\":13")).isEmpty())
        assertTrue(parse(clip.replace("false","true")).isEmpty())
        assertTrue(parse(clip.replace("\"paid\":false,", "")).isEmpty())
        assertTrue(KidFeed.parse(response("""{"items":[$clip]}""")).isEmpty())
    }

    @Test fun missingOrExpiredPlaylistDoesNotBecomeRecommendations() {
        assertTrue(KidCatalog.playlist(response("""{"playlist_created":false}""")).isEmpty())
        assertTrue(runCatching {
            KidCatalog.playlist(JsonParser.parseString("""{"code":-101}""").asJsonObject)
        }.isFailure)
    }
}
