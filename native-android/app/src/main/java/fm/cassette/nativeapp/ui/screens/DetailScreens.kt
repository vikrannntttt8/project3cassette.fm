package fm.cassette.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fm.cassette.nativeapp.data.AlbumDetail
import fm.cassette.nativeapp.data.ArtistDetail
import fm.cassette.nativeapp.data.LocalPlaylist
import fm.cassette.nativeapp.data.ShelfItem
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.ui.components.TrackListRow

@Composable
fun AlbumDetailScreen(
    detail: AlbumDetail?,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        }

        if (loading || detail == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 140.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = detail.thumbnail,
                        contentDescription = detail.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(180.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF18181B))
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(detail.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (detail.subtitle.isNotBlank()) {
                        Text(detail.subtitle, color = Color(0xFFA1A1AA), fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    if (detail.tracks.isNotEmpty()) {
                        Button(
                            onClick = { onPlayTrack(detail.tracks.first(), detail.tracks) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            items(detail.tracks) { track ->
                TrackListRow(
                    track = track,
                    isActive = track.id == activeTrackId,
                    isLiked = likedIds.contains(track.id),
                    onClick = { onPlayTrack(track, detail.tracks) },
                    onToggleLike = { onToggleLike(track) },
                    onMoreClick = { onTrackMore(track) }
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    detail: ArtistDetail?,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenShelfItem: (ShelfItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        }

        if (loading || detail == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 140.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(detail.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    if (detail.subscribers.isNotBlank()) {
                        Text(detail.subscribers, color = Color(0xFFA1A1AA), fontSize = 13.sp)
                    }
                }
            }

            if (detail.topSongs.isNotEmpty()) {
                item { SectionHeader("Top Songs") }
                items(detail.topSongs) { track ->
                    TrackListRow(
                        track = track,
                        isActive = track.id == activeTrackId,
                        isLiked = likedIds.contains(track.id),
                        onClick = { onPlayTrack(track, detail.topSongs) },
                        onToggleLike = { onToggleLike(track) },
                        onMoreClick = { onTrackMore(track) }
                    )
                }
            }

            if (detail.albums.isNotEmpty()) {
                item { SectionHeader("Releases") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(detail.albums) { item ->
                            ShelfCard(item = item, onClick = { onOpenShelfItem(item) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LocalPlaylistDetailScreen(
    playlist: LocalPlaylist?,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        }

        if (playlist == null) return

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 140.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val thumb = playlist.tracks.firstOrNull()?.thumbnail
                    if (!thumb.isNullOrBlank()) {
                        AsyncImage(
                            model = thumb,
                            contentDescription = playlist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(160.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF18181B))
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    Text(playlist.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("${playlist.tracks.size} tracks", color = Color(0xFFA1A1AA), fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    if (playlist.tracks.isNotEmpty()) {
                        Button(
                            onClick = { onPlayTrack(playlist.tracks.first(), playlist.tracks) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (playlist.tracks.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No tracks yet — tap ⋮ on any song to add it here", color = Color(0xFF71717A), fontSize = 13.sp)
                    }
                }
            }
            items(playlist.tracks) { track ->
                TrackListRow(
                    track = track,
                    isActive = track.id == activeTrackId,
                    isLiked = likedIds.contains(track.id),
                    onClick = { onPlayTrack(track, playlist.tracks) },
                    onToggleLike = { onToggleLike(track) },
                    onMoreClick = { onTrackMore(track) }
                )
            }
        }
    }
}
