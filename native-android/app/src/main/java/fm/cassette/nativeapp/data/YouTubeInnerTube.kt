package fm.cassette.nativeapp.data

import fm.cassette.nativeapp.auth.AuthManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class YouTubeInnerTube(private val auth: AuthManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun webContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20241120.01.00")
            put("hl", "en")
            put("gl", "IN")
        })
    }

    private fun androidMusicContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "ANDROID_MUSIC")
            put("clientVersion", "7.16.53")
            put("androidSdkVersion", 34)
            put("hl", "en")
            put("gl", "IN")
        })
    }

    private suspend fun postWeb(endpoint: String, body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        body.put("context", webContext())
        val reqBuilder = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMedia))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20241120.01.00")

        auth.cookie?.let { cookie ->
            reqBuilder.header("Cookie", cookie)
            auth.buildSapisidHash()?.let { hash ->
                reqBuilder.header("Authorization", hash)
            }
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string() ?: return@withContext null
                JSONObject(raw)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchAccountProfile(): UserProfile? {
        if (!auth.isLoggedIn()) return null
        val json = postWeb("account/account_menu", JSONObject()) ?: return null
        val header = json.optJSONArray("actions")
            ?.optJSONObject(0)
            ?.optJSONObject("openPopupAction")
            ?.optJSONObject("popup")
            ?.optJSONObject("multiPageMenuRenderer")
            ?.optJSONObject("header")
            ?.optJSONObject("activeAccountHeaderRenderer") ?: return null

        val name = header.optJSONObject("accountName")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?: "YouTube Music"
        val handle = header.optJSONObject("channelHandle")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?: "@youtubemusic"
        val thumbs = header.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
        val avatar = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
        val profile = UserProfile(name = name, handle = handle, avatarUrl = avatar, isLoggedIn = true)
        auth.userProfile = profile
        return profile
    }

    suspend fun getHomeFeed(): HomeFeed {
        val json = postWeb("browse", JSONObject().put("browseId", "FEmusic_home")) ?: return HomeFeed()
        val quickPicks = mutableListOf<Track>()
        val listenAgain = mutableListOf<Track>()
        val shelves = mutableListOf<Pair<String, List<ShelfItem>>>()

        val sectionContents = json.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        parseHomeSections(sectionContents, quickPicks, listenAgain, shelves)

        // Fetch 1 continuation if quick picks wasn't in initial batch
        val contToken = json.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("continuations")
            ?.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation")

        if (!contToken.isNullOrBlank()) {
            val contJson = postWeb("browse", JSONObject().put("continuation", contToken))
            val contSections = contJson?.optJSONObject("continuationContents")
                ?.optJSONObject("sectionListContinuation")
                ?.optJSONArray("contents")
            parseHomeSections(contSections, quickPicks, listenAgain, shelves)
        }

        // If Quick Picks still empty, generate algorithmic radio from liked music or top song
        if (quickPicks.isEmpty() && auth.isLoggedIn()) {
            val lib = getLibrary()
            if (listenAgain.isEmpty()) listenAgain.addAll(lib.likedSongs.take(8))
            val seed = lib.likedSongs.firstOrNull()?.id
            if (seed != null) {
                quickPicks.addAll(getUpNext(seed).take(16))
            }
        }
        if (quickPicks.isEmpty()) {
            quickPicks.addAll(search("top hits songs", "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D").songs.take(16))
        }

        return HomeFeed(quickPicks = quickPicks, listenAgain = listenAgain, shelves = shelves)
    }

    private fun parseHomeSections(
        sections: JSONArray?,
        quickPicks: MutableList<Track>,
        listenAgain: MutableList<Track>,
        shelves: MutableList<Pair<String, List<ShelfItem>>>
    ) {
        if (sections == null) return
        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            val carousel = sec.optJSONObject("musicCarouselShelfRenderer") ?: continue
            val title = carousel.optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optString("text") ?: continue
            val itemsArr = carousel.optJSONArray("contents") ?: continue
            val lower = title.lowercase()

            if (lower.contains("quick picks") || lower.contains("trending songs") || lower.contains("song mixes") || lower.contains("daily discover")) {
                for (j in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(j) ?: continue
                    val track = parseResponsiveItem(item.optJSONObject("musicResponsiveListItemRenderer"))
                    if (track != null && quickPicks.none { it.id == track.id }) quickPicks.add(track)
                }
            } else if (lower.contains("listen again") || lower.contains("keep listening")) {
                for (j in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(j) ?: continue
                    val track = parseResponsiveItem(item.optJSONObject("musicResponsiveListItemRenderer"))
                        ?: parseTwoRowAsTrack(item.optJSONObject("musicTwoRowItemRenderer"))
                    if (track != null && listenAgain.none { it.id == track.id }) listenAgain.add(track)
                }
            } else {
                val shelfList = mutableListOf<ShelfItem>()
                for (j in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(j) ?: continue
                    val twoRow = item.optJSONObject("musicTwoRowItemRenderer")
                    if (twoRow != null) {
                        parseTwoRowShelfItem(twoRow)?.let { shelfList.add(it) }
                    } else {
                        val resp = parseResponsiveItem(item.optJSONObject("musicResponsiveListItemRenderer"))
                        if (resp != null && quickPicks.none { it.id == resp.id }) {
                            quickPicks.add(resp)
                        }
                    }
                }
                if (shelfList.isNotEmpty()) shelves.add(title to shelfList)
            }
        }
    }

    suspend fun search(query: String, params: String? = null): SearchResults {
        val reqBody = JSONObject().put("query", query)
        if (!params.isNullOrBlank()) reqBody.put("params", params)
        val json = postWeb("search", reqBody) ?: return SearchResults()
        val songs = mutableListOf<Track>()
        val albums = mutableListOf<ShelfItem>()
        val artists = mutableListOf<ShelfItem>()

        val tabs = json.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
        val secList = tabs?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents") ?: return SearchResults()

        for (i in 0 until secList.length()) {
            val sec = secList.optJSONObject(i) ?: continue
            val shelf = sec.optJSONObject("musicShelfRenderer") ?: continue
            val contents = shelf.optJSONArray("contents") ?: continue
            for (j in 0 until contents.length()) {
                val r = contents.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val browseId = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId") ?: ""
                val pageType = r.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType") ?: ""

                when {
                    pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC") -> {
                        val title = extractFlexText(r, 0)
                        val sub = extractFlexText(r, 1)
                        val thumb = extractThumb(r)
                        if (browseId.isNotBlank() && title.isNotBlank()) {
                            artists.add(ShelfItem(browseId, browseId, title, sub, thumb, "artist"))
                        }
                    }
                    pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPRE") -> {
                        val title = extractFlexText(r, 0)
                        val sub = extractFlexText(r, 1)
                        val thumb = extractThumb(r)
                        if (browseId.isNotBlank() && title.isNotBlank()) {
                            albums.add(ShelfItem(browseId, browseId, title, sub, thumb, "album"))
                        }
                    }
                    else -> {
                        parseResponsiveItem(r)?.let { songs.add(it) }
                    }
                }
            }
        }
        return SearchResults(songs = songs, albums = albums, artists = artists)
    }

    suspend fun getLibrary(): LibraryData {
        val liked = mutableListOf<Track>()
        val playlists = mutableListOf<ShelfItem>()

        // 1. Liked Songs (VLLM)
        val lmJson = postWeb("browse", JSONObject().put("browseId", "VLLM"))
        if (lmJson != null) {
            val playlistContents = lmJson.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONObject("secondaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?.optJSONObject(0)
                ?.optJSONObject("musicPlaylistShelfRenderer")
                ?.optJSONArray("contents")
            if (playlistContents != null) {
                for (i in 0 until playlistContents.length()) {
                    val r = playlistContents.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    parseResponsiveItem(r)?.let { liked.add(it) }
                }
            }
        }

        // 2. User Library Playlists & Saved Albums
        val libJson = postWeb("browse", JSONObject().put("browseId", "FEmusic_library_landing"))
        val gridItems = libJson?.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?.optJSONObject(0)
            ?.optJSONObject("gridRenderer")
            ?.optJSONArray("items")

        if (gridItems != null) {
            for (i in 0 until gridItems.length()) {
                val twoRow = gridItems.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                val item = parseTwoRowShelfItem(twoRow) ?: continue
                if (item.browseId != "VLLM" && item.browseId != "LM") {
                    playlists.add(item)
                }
            }
        }

        return LibraryData(likedSongs = liked, playlists = playlists)
    }

    suspend fun getAlbumOrPlaylist(browseId: String): AlbumDetail? {
        val json = postWeb("browse", JSONObject().put("browseId", browseId)) ?: return null
        val twoCol = json.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
        val header = twoCol?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveHeaderRenderer")

        val title = header?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Collection"
        val subtitle = extractRunsText(header?.optJSONObject("subtitle"))
        val thumb = extractThumbFromObj(header?.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))

        val secContents = twoCol?.optJSONObject("secondaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?.optJSONObject(0)
        val shelf = secContents?.optJSONObject("musicShelfRenderer")
            ?: secContents?.optJSONObject("musicPlaylistShelfRenderer")
        val items = shelf?.optJSONArray("contents")

        val tracks = mutableListOf<Track>()
        if (items != null) {
            for (i in 0 until items.length()) {
                val r = items.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val parsed = parseResponsiveItem(r, fallbackThumb = thumb, fallbackAlbum = title)
                if (parsed != null) tracks.add(parsed)
            }
        }

        return AlbumDetail(
            browseId = browseId,
            title = title,
            subtitle = subtitle,
            thumbnail = thumb,
            tracks = tracks
        )
    }

    suspend fun getArtist(browseId: String): ArtistDetail? {
        val json = postWeb("browse", JSONObject().put("browseId", browseId)) ?: return null
        val header = json.optJSONObject("header")?.optJSONObject("musicImmersiveHeaderRenderer")
            ?: json.optJSONObject("header")?.optJSONObject("musicVisualHeaderRenderer")
        val name = header?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Artist"
        val subs = header?.optJSONObject("subscriptionButton")
            ?.optJSONObject("subscribeButtonRenderer")
            ?.optJSONObject("subscriberCountText")
            ?.optJSONArray("runs")
            ?.optJSONObject(0)
            ?.optString("text") ?: ""
        val thumb = extractThumbFromObj(header?.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))

        val topSongs = mutableListOf<Track>()
        val albums = mutableListOf<ShelfItem>()

        val sections = json.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                val songShelf = sec.optJSONObject("musicShelfRenderer")
                if (songShelf != null) {
                    val arr = songShelf.optJSONArray("contents") ?: continue
                    for (j in 0 until arr.length()) {
                        val r = arr.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                        parseResponsiveItem(r, fallbackArtist = name)?.let { topSongs.add(it) }
                    }
                }
                val carousel = sec.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val arr = carousel.optJSONArray("contents") ?: continue
                    for (j in 0 until arr.length()) {
                        val twoRow = arr.optJSONObject(j)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        parseTwoRowShelfItem(twoRow)?.let { albums.add(it) }
                    }
                }
            }
        }

        return ArtistDetail(
            browseId = browseId,
            name = name,
            subscribers = subs,
            thumbnail = thumb,
            topSongs = topSongs,
            albums = albums
        )
    }

    suspend fun getUpNext(videoId: String): List<Track> {
        val body = JSONObject().apply {
            put("videoId", videoId)
            put("isAudioOnly", true)
        }
        val json = postWeb("next", body) ?: return emptyList()
        val list = mutableListOf<Track>()
        val contents = json.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicQueueRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("playlistPanelRenderer")
            ?.optJSONArray("contents") ?: return emptyList()

        for (i in 0 until contents.length()) {
            val item = contents.optJSONObject(i)?.optJSONObject("playlistPanelVideoRenderer") ?: continue
            val vid = item.optString("videoId")
            if (vid.isBlank() || vid == videoId) continue
            val title = extractRunsText(item.optJSONObject("title"))
            val artist = item.optJSONObject("longBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                ?: extractRunsText(item.optJSONObject("shortBylineText"))
            val thumbs = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url") ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
            list.add(Track(id = vid, title = title, artist = artist.ifBlank { "YouTube Music" }, thumbnail = thumb))
        }
        return list
    }

    suspend fun resolveAudioStreamUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("context", androidMusicContext())
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val reqBuilder = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMedia))
            .header("User-Agent", "com.google.android.apps.youtube.music/7.16.53 (Linux; U; Android 14) gzip")
            .header("X-YouTube-Client-Name", "21")
            .header("X-YouTube-Client-Version", "7.16.53")

        auth.cookie?.let { reqBuilder.header("Cookie", it) }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string() ?: return@withContext null
                val json = JSONObject(raw)
                val adaptive = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return@withContext null
                var bestUrl: String? = null
                var bestBitrate = -1
                for (i in 0 until adaptive.length()) {
                    val fmt = adaptive.optJSONObject(i) ?: continue
                    val mime = fmt.optString("mimeType")
                    val url = fmt.optString("url")
                    if (mime.startsWith("audio/") && url.isNotBlank()) {
                        val bitrate = fmt.optInt("bitrate", 0)
                        val isMp4 = mime.contains("mp4")
                        val score = bitrate + (if (isMp4) 50000 else 0)
                        if (score > bestBitrate) {
                            bestBitrate = score
                            bestUrl = url
                        }
                    }
                }
                bestUrl
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun setLike(videoId: String, like: Boolean): Boolean {
        if (!auth.isLoggedIn()) return false
        val endpoint = if (like) "like/like" else "like/removelike"
        val body = JSONObject().put("target", JSONObject().put("videoId", videoId))
        return postWeb(endpoint, body) != null
    }

    // ── Parsing Helpers ──────────────────────────────────────────────────

    private fun parseResponsiveItem(
        r: JSONObject?,
        fallbackThumb: String = "",
        fallbackArtist: String = "",
        fallbackAlbum: String? = null
    ): Track? {
        if (r == null) return null
        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: r.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val title = extractFlexText(r, 0).ifBlank { return null }
        val artistLine = extractFlexText(r, 1)
        val artist = artistLine.split("•").firstOrNull()?.trim().orEmpty().ifBlank { fallbackArtist.ifBlank { "YouTube Music" } }
        val artistId = r.optJSONArray("flexColumns")
            ?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")
            ?.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId")
            ?.takeIf { it.startsWith("UC") }

        val thumb = extractThumb(r).ifBlank { fallbackThumb }.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        return Track(
            id = videoId,
            title = title,
            artist = artist,
            artistId = artistId,
            album = fallbackAlbum,
            thumbnail = thumb
        )
    }

    private fun parseTwoRowAsTrack(r: JSONObject?): Track? {
        if (r == null) return null
        val vid = r.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")
            ?: return null
        if (vid.isBlank()) return null
        val title = extractRunsText(r.optJSONObject("title"))
        val artist = extractRunsText(r.optJSONObject("subtitle")).split("•").firstOrNull()?.trim().orEmpty().ifBlank { "YouTube Music" }
        val thumb = extractThumbFromObj(r.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer"))
        return Track(id = vid, title = title, artist = artist, thumbnail = thumb)
    }

    private fun parseTwoRowShelfItem(r: JSONObject): ShelfItem? {
        val title = extractRunsText(r.optJSONObject("title"))
        val subtitle = extractRunsText(r.optJSONObject("subtitle"))
        val browseId = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId") ?: ""
        if (browseId.isBlank() || title.isBlank()) return null
        val thumb = extractThumbFromObj(r.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer"))
        val type = when {
            browseId.startsWith("MPRE") -> "album"
            browseId.startsWith("UC") -> "artist"
            else -> "playlist"
        }
        return ShelfItem(id = browseId, browseId = browseId, title = title, subtitle = subtitle, thumbnail = thumb, type = type)
    }

    private fun extractFlexText(r: JSONObject, colIdx: Int): String {
        val textObj = r.optJSONArray("flexColumns")
            ?.optJSONObject(colIdx)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
        return extractRunsText(textObj)
    }

    private fun extractRunsText(obj: JSONObject?): String {
        val runs = obj?.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text") ?: "")
        }
        return sb.toString().trim()
    }

    private fun extractThumb(r: JSONObject): String {
        return extractThumbFromObj(r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))
    }

    private fun extractThumbFromObj(renderer: JSONObject?): String {
        val thumbs = renderer?.optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: return ""
        if (thumbs.length() == 0) return ""
        return thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: ""
    }
}
