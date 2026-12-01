package fm.cassette.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import fm.cassette.nativeapp.data.ShelfItem
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.data.UserProfile
import fm.cassette.nativeapp.ui.components.TrackListRow

@Composable
fun LibraryScreen(
    user: UserProfile?,
    library: LibraryData,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onSignInClick: () -> Unit,
    onSignOutClick: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onOpenShelfItem: (ShelfItem) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    if (user == null || !user.isLoggedIn) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("cassette.fm", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onSignInClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Sign in with Google", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!user.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = user.avatarUrl,
                    contentDescription = user.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF18181B))
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(user.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(user.handle, color = Color(0xFF71717A), fontSize = 12.sp)
            }
            TextButton(onClick = onSignOutClick) {
                Text("Sign out", color = Color(0xFFA1A1AA), fontSize = 13.sp)
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text("Playlists (${library.playlists.size})") },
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
                label = { Text("Liked (${library.likedSongs.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color.White,
                    selectedLabelColor = Color.Black,
                    containerColor = Color(0xFF141418),
                    labelColor = Color(0xFFA1A1AA)
                )
            )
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
            } else {
                items(library.likedSongs) { track ->
                    TrackListRow(
                        track = track,
                        isActive = track.id == activeTrackId,
                        isLiked = likedIds.contains(track.id),
                        onClick = { onPlayTrack(track, library.likedSongs) },
                        onToggleLike = { onToggleLike(track) }
                    )
                }
            }
        }
    }
}
