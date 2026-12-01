package fm.cassette.nativeapp.data

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnail: String = "",
    val durationSec: Int = 0
)

data class ShelfItem(
    val id: String,
    val browseId: String,
    val title: String,
    val subtitle: String = "",
    val thumbnail: String = "",
    val type: String = "playlist" // "song" | "album" | "playlist" | "artist"
)

data class HomeFeed(
    val quickPicks: List<Track> = emptyList(),
    val listenAgain: List<Track> = emptyList(),
    val shelves: List<Pair<String, List<ShelfItem>>> = emptyList()
)

data class SearchResults(
    val songs: List<Track> = emptyList(),
    val albums: List<ShelfItem> = emptyList(),
    val artists: List<ShelfItem> = emptyList()
)

data class AlbumDetail(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String,
    val tracks: List<Track>
)

data class ArtistDetail(
    val browseId: String,
    val name: String,
    val subscribers: String = "",
    val thumbnail: String = "",
    val topSongs: List<Track> = emptyList(),
    val albums: List<ShelfItem> = emptyList()
)

data class LibraryData(
    val likedSongs: List<Track> = emptyList(),
    val playlists: List<ShelfItem> = emptyList()
)

data class UserProfile(
    val name: String,
    val handle: String,
    val avatarUrl: String? = null,
    val isLoggedIn: Boolean = false
)

enum class RepeatMode { OFF, ALL, ONE }

data class StreamResolution(
    val url: String,
    val source: String // e.g. "YouTube", "JioSaavn 320k"
)
