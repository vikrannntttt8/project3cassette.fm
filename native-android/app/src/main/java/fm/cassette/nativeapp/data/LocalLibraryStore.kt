package fm.cassette.nativeapp.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LocalPlaylist(
    val id: String,
    val name: String,
    val tracks: List<Track> = emptyList()
)

class LocalLibraryStore(context: Context) {
    private val prefs = context.getSharedPreferences("cassette_local_lib", Context.MODE_PRIVATE)

    private val _likedSongs = MutableStateFlow(loadTrackList(KEY_LIKED))
    val likedSongs: StateFlow<List<Track>> = _likedSongs.asStateFlow()

    private val _recentlyPlayed = MutableStateFlow(loadTrackList(KEY_RECENT))
    val recentlyPlayed: StateFlow<List<Track>> = _recentlyPlayed.asStateFlow()

    private val _playlists = MutableStateFlow(loadPlaylists())
    val playlists: StateFlow<List<LocalPlaylist>> = _playlists.asStateFlow()

    fun toggleLike(track: Track): Boolean {
        val current = _likedSongs.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == track.id }
        val nowLiked = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            false
        } else {
            current.add(0, track)
            true
        }
        _likedSongs.value = current
        saveTrackList(KEY_LIKED, current)
        return nowLiked
    }

    fun recordPlay(track: Track) {
        val current = _recentlyPlayed.value.toMutableList()
        current.removeAll { it.id == track.id }
        current.add(0, track)
        val trimmed = current.take(20)
        _recentlyPlayed.value = trimmed
        saveTrackList(KEY_RECENT, trimmed)
    }

    fun createPlaylist(name: String, initialTrack: Track? = null): LocalPlaylist {
        val trimmed = name.trim().ifBlank { "Untitled Playlist" }
        val pl = LocalPlaylist(
            id = "local_${System.currentTimeMillis()}",
            name = trimmed,
            tracks = listOfNotNull(initialTrack)
        )
        val updated = listOf(pl) + _playlists.value
        _playlists.value = updated
        savePlaylists(updated)
        return pl
    }

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        val updated = _playlists.value.map { pl ->
            if (pl.id == playlistId && pl.tracks.none { it.id == track.id }) {
                pl.copy(tracks = pl.tracks + track)
            } else pl
        }
        _playlists.value = updated
        savePlaylists(updated)
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val updated = _playlists.value.map { pl ->
            if (pl.id == playlistId) pl.copy(tracks = pl.tracks.filterNot { it.id == trackId }) else pl
        }
        _playlists.value = updated
        savePlaylists(updated)
    }

    fun deletePlaylist(playlistId: String) {
        val updated = _playlists.value.filterNot { it.id == playlistId }
        _playlists.value = updated
        savePlaylists(updated)
    }

    private fun trackToJson(t: Track): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        put("artistId", t.artistId ?: "")
        put("album", t.album ?: "")
        put("albumId", t.albumId ?: "")
        put("thumbnail", t.thumbnail)
        put("durationSec", t.durationSec)
    }

    private fun jsonToTrack(o: JSONObject): Track = Track(
        id = o.optString("id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        artistId = o.optString("artistId").takeIf { it.isNotBlank() },
        album = o.optString("album").takeIf { it.isNotBlank() },
        albumId = o.optString("albumId").takeIf { it.isNotBlank() },
        thumbnail = o.optString("thumbnail"),
        durationSec = o.optInt("durationSec", 0)
    )

    private fun loadTrackList(key: String): List<Track> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let(::jsonToTrack)?.takeIf { it.id.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveTrackList(key: String, list: List<Track>) {
        val arr = JSONArray()
        list.forEach { arr.put(trackToJson(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun loadPlaylists(): List<LocalPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tracksArr = o.optJSONArray("tracks") ?: JSONArray()
                val tracks = (0 until tracksArr.length()).mapNotNull { j ->
                    tracksArr.optJSONObject(j)?.let(::jsonToTrack)
                }
                LocalPlaylist(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    tracks = tracks
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun savePlaylists(list: List<LocalPlaylist>) {
        val arr = JSONArray()
        list.forEach { pl ->
            arr.put(JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("tracks", JSONArray().apply { pl.tracks.forEach { put(trackToJson(it)) } })
            })
        }
        prefs.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_LIKED = "liked_tracks"
        private const val KEY_RECENT = "recent_tracks"
        private const val KEY_PLAYLISTS = "local_playlists"
    }
}
