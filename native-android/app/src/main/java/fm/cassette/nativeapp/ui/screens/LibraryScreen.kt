package fm.cassette.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fm.cassette.nativeapp.data.LibraryData
import fm.cassette.nativeapp.data.LocalPlaylist
import fm.cassette.nativeapp.data.ShelfItem
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.data.UserProfile
import fm.cassette.nativeapp.ui.components.TrackListRow

@Composable
fun LibraryScreen(
    user: UserProfile?,
    library: LibraryData,
    localPlaylists: List<LocalPlaylist>,
    localLikedSongs: List<Track>,
    offlineTracks: List<Track>,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onSignInClick: () -> Unit,
    onSignOutClick: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onOpenLocalPlaylist: (LocalPlaylist) -> Unit,
    onOpenImporter: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenShelfItem: (ShelfItem) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    // Merge local + remote liked songs (deduplicated by track id)
    val mergedLiked = remember(localLikedSongs, library.likedSongs) {
        (localLikedSongs + library.likedSongs).distinctBy { it.id }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = Color(0xFF141418),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("New Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name", color = Color(0xFF71717A)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color(0xFF27272A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            onCreatePlaylist(newPlaylistName.trim())
                            newPlaylistName = ""
                            showCreateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                ) {
                    Text("Create", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = Color(0xFFA1A1AA))
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Account Banner
        Surface(
            color = Color(0xFF111114),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (user != null && user.isLoggedIn) {
                    if (!user.avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = user.avatarUrl,
                            contentDescription = user.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF18181B))
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(user.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("YouTube Music Synced", color = Color(0xFF71717A), fontSize = 12.sp)
                    }
                    TextButton(onClick = onSignOutClick) {
                        Text("Sign out", color = Color(0xFFA1A1AA), fontSize = 13.sp)
                    }
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Library", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("Sign in to sync YouTube Music", color = Color(0xFF71717A), fontSize = 12.sp)
                    }
                    Button(
                        onClick = onSignInClick,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Sign in", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Filter Chips + New Playlist / Import
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("Playlists (${localPlaylists.size + library.playlists.size})", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black,
                        containerColor = Color(0xFF141418),
                        labelColor = Color(0xFFA1A1AA)
                    )
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("Liked (${mergedLiked.size})", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black,
                        containerColor = Color(0xFF141418),
                        labelColor = Color(0xFFA1A1AA)
                    )
                )
                FilterChip(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    label = { Text("Offline (${offlineTracks.size})", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black,
                        containerColor = Color(0xFF141418),
                        labelColor = Color(0xFFA1A1AA)
                    )
                )
            }
            if (selectedTab == 0) {
                Row {
                    TextButton(onClick = onOpenImporter) {
                        Text("Import", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    }
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "New Playlist", tint = Color.White)
                    }
                }
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 140.dp)
        ) {
            if (selectedTab == 0) {
                if (localPlaylists.isEmpty() && library.playlists.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Tap + to create a playlist", color = Color(0xFF71717A), fontSize = 14.sp)
                        }
                    }
                }
                items(localPlaylists, key = { it.id }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenLocalPlaylist(pl) }
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val thumb = pl.tracks.firstOrNull()?.thumbnail
                        if (!thumb.isNullOrBlank()) {
                            AsyncImage(
                                model = thumb,
                                contentDescription = pl.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF18181B))
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF18181B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.QueueMusic, contentDescription = null, tint = Color(0xFF71717A))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.tracks.size} tracks", color = Color(0xFF71717A), fontSize = 13.sp)
                        }
                        IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFF71717A), modifier = Modifier.size(20.dp))
                        }
                    }
                }
                items(library.playlists) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenShelfItem(pl) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = pl.thumbnail,
                            contentDescription = pl.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF18181B))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (pl.subtitle.isNotBlank()) {
                                Text(pl.subtitle, color = Color(0xFF71717A), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else if (selectedTab == 1) {
                if (mergedLiked.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No liked songs yet", color = Color(0xFF71717A), fontSize = 14.sp)
                        }
                    }
                }
                items(mergedLiked) { track ->
                    TrackListRow(
                        track = track,
                        isActive = track.id == activeTrackId,
                        isLiked = likedIds.contains(track.id),
                        onClick = { onPlayTrack(track, mergedLiked) },
                        onToggleLike = { onToggleLike(track) },
                        onMoreClick = { onTrackMore(track) }
                    )
                }
            } else if (selectedTab == 2) {
                if (offlineTracks.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No offline tracks yet — tap ⋮ on any song to download", color = Color(0xFF71717A), fontSize = 13.sp)
                        }
                    }
                }
                items(offlineTracks) { track ->
                    TrackListRow(
                        track = track,
                        isActive = track.id == activeTrackId,
                        isLiked = likedIds.contains(track.id),
                        onClick = { onPlayTrack(track, offlineTracks) },
                        onToggleLike = { onToggleLike(track) },
                        onMoreClick = { onTrackMore(track) }
                    )
                }
            }
        }
    }
}
