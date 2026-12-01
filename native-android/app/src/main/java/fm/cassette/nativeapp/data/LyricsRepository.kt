package fm.cassette.nativeapp.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class LyricsResult(
    val synced: List<LyricLine> = emptyList(),
    val plain: List<String> = emptyList(),
    val source: String = ""
)

class LyricsRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val cache = mutableMapOf<String, LyricsResult>()

    suspend fun fetchLyrics(title: String, artist: String, durationSec: Int = 0): LyricsResult =
        withContext(Dispatchers.IO) {
            val cacheKey = "${title.lowercase()}|${artist.lowercase()}"
            cache[cacheKey]?.let { return@withContext it }

            val cleanTitle = title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").trim()
            val cleanArtist = artist.split(",", "&").firstOrNull()?.trim().orEmpty()

            // 1. Exact get
            val encTitle = URLEncoder.encode(cleanTitle, "UTF-8")
            val encArtist = URLEncoder.encode(cleanArtist, "UTF-8")
            val getUrl = buildString {
                append("https://lrclib.net/api/get?track_name=$encTitle&artist_name=$encArtist")
                if (durationSec > 0) append("&duration=$durationSec")
            }
            tryFetchObject(getUrl)?.let {
                cache[cacheKey] = it
                return@withContext it
            }

            // 2. Search fallback
            val q = URLEncoder.encode("$cleanTitle $cleanArtist".trim(), "UTF-8")
            tryFetchSearch("https://lrclib.net/api/search?q=$q")?.let {
                cache[cacheKey] = it
                return@withContext it
            }

            LyricsResult()
        }

    private fun tryFetchObject(url: String): LyricsResult? = try {
        val req = Request.Builder().url(url).header("User-Agent", "cassette.fm-android/1.0").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            parseLyricsJson(JSONObject(resp.body?.string() ?: return null))
        }
    } catch (_: Exception) {
        null
    }

    private fun tryFetchSearch(url: String): LyricsResult? = try {
        val req = Request.Builder().url(url).header("User-Agent", "cassette.fm-android/1.0").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONArray(resp.body?.string() ?: return null)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = parseLyricsJson(obj)
                if (parsed.synced.isNotEmpty() || parsed.plain.isNotEmpty()) return parsed
            }
            null
        }
    } catch (_: Exception) {
        null
    }

    private fun parseLyricsJson(obj: JSONObject): LyricsResult {
        val syncedRaw = obj.optString("syncedLyrics")
        val plainRaw = obj.optString("plainLyrics")
        val synced = if (syncedRaw.isNotBlank() && syncedRaw != "null") parseLrc(syncedRaw) else emptyList()
        val plain = if (plainRaw.isNotBlank() && plainRaw != "null") {
            plainRaw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        return LyricsResult(synced = synced, plain = plain, source = "LRCLIB")
    }

    private fun parseLrc(lrc: String): List<LyricLine> {
        val regex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]")
        val lines = mutableListOf<LyricLine>()
        for (rawLine in lrc.lines()) {
            val matches = regex.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val text = rawLine.replace(regex, "").trim()
            if (text.isEmpty()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                lines.add(LyricLine(timeMs = min * 60_000L + sec * 1000L + ms, text = text))
            }
        }
        return lines.sortedBy { it.timeMs }
    }
}
