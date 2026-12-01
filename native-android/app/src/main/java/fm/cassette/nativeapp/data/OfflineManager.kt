package fm.cassette.nativeapp.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class OfflineManager(
    context: Context,
    private val innerTube: YouTubeInnerTube
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("cassette_offline", Context.MODE_PRIVATE)
    private val offlineDir = File(context.filesDir, "offline").apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _downloadedTracks = MutableStateFlow(loadDownloadedTracks())
    val downloadedTracks: StateFlow<List<Track>> = _downloadedTracks.asStateFlow()

    private val _downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingIds: StateFlow<Set<String>> = _downloadingIds.asStateFlow()

    fun isDownloaded(trackId: String): Boolean = getOfflineFile(trackId) != null

    fun getOfflineFile(trackId: String): File? {
        val f = File(offlineDir, "${safeName(trackId)}.m4a")
        return if (f.exists() && f.length() > 1024L) f else null
    }

    fun downloadTrack(track: Track) {
        if (isDownloaded(track.id) || _downloadingIds.value.contains(track.id)) return
        _downloadingIds.value = _downloadingIds.value + track.id
        scope.launch {
            try {
                val resolved = innerTube.resolveAudioStreamUrl(track.id, track.title, track.artist)
                if (resolved != null) {
                    val req = Request.Builder().url(resolved.url).build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = resp.body?.bytes()
                            if (bytes != null && bytes.size > 1024) {
                                val outFile = File(offlineDir, "${safeName(track.id)}.m4a")
                                outFile.writeBytes(bytes)
                                val updated = (listOf(track) + _downloadedTracks.value).distinctBy { it.id }
                                _downloadedTracks.value = updated
                                saveDownloadedTracks(updated)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                _downloadingIds.value = _downloadingIds.value - track.id
            }
        }
    }

    fun removeDownload(trackId: String) {
        File(offlineDir, "${safeName(trackId)}.m4a").delete()
        val updated = _downloadedTracks.value.filterNot { it.id == trackId }
        _downloadedTracks.value = updated
        saveDownloadedTracks(updated)
    }

    fun clearAllDownloads() {
        offlineDir.listFiles()?.forEach { it.delete() }
        _downloadedTracks.value = emptyList()
        prefs.edit().remove(KEY_TRACKS).apply()
    }

    fun totalSizeMb(): String {
        val bytes = offlineDir.listFiles()?.sumOf { it.length() } ?: 0L
        val mb = bytes / (1024.0 * 1024.0)
        return "%.1f MB".format(mb)
    }

    private fun safeName(id: String): String = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    private fun loadDownloadedTracks(): List<Track> {
        val raw = prefs.getString(KEY_TRACKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                if (id.isBlank() || getOfflineFile(id) == null) return@mapNotNull null
                Track(
                    id = id,
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    artistId = o.optString("artistId").takeIf { it.isNotBlank() },
                    album = o.optString("album").takeIf { it.isNotBlank() },
                    albumId = o.optString("albumId").takeIf { it.isNotBlank() },
                    thumbnail = o.optString("thumbnail"),
                    durationSec = o.optInt("durationSec", 0)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveDownloadedTracks(list: List<Track>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("artist", t.artist)
                put("artistId", t.artistId ?: "")
                put("album", t.album ?: "")
                put("albumId", t.albumId ?: "")
                put("thumbnail", t.thumbnail)
                put("durationSec", t.durationSec)
            })
        }
        prefs.edit().putString(KEY_TRACKS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_TRACKS = "offline_tracks"
    }
}
