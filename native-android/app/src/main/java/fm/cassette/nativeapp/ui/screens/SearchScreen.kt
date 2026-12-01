package fm.cassette.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fm.cassette.nativeapp.data.SearchResults
import fm.cassette.nativeapp.data.ShelfItem
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.ui.components.TrackListRow

@Composable
fun SearchScreen(
    query: String,
    results: SearchResults,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenShelfItem: (ShelfItem) -> Unit
) {
    var selectedFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Songs, 2=Albums, 3=Artists
    val hasResults = results.songs.isNotEmpty() || results.albums.isNotEmpty() || results.artists.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search songs, albums, artists", color = Color(0xFF71717A)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Color(0xFFA1A1AA)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Color(0xFFA1A1AA))
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF3F3F46),
                unfocusedBorderColor = Color(0xFF27272A),
                focusedContainerColor = Color(0xFF0E0E11),
                unfocusedContainerColor = Color(0xFF0E0E11),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )

        if (hasResults) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("All", "Songs", "Albums", "Artists").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = selectedFilter == idx,
                        onClick = { selectedFilter = idx },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color.White,
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF141418),
                            labelColor = Color(0xFFA1A1AA)
                        )
                    )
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
            // Top Result Hero (in All tab)
            if (selectedFilter == 0 && results.songs.isNotEmpty()) {
                val top = results.songs.first()
                item {
                    SectionHeader("Top Result")
                    Surface(
                        color = Color(0xFF141418),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clickable { onPlayTrack(top, results.songs) }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = top.thumbnail,
                                contentDescription = top.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1C1C22))
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = top.title,
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = top.artist,
                                    color = Color(0xFFA1A1AA),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable { onPlayTrack(top, results.songs) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.Black)
                            }
                        }
                    }
                }
            }

            if ((selectedFilter == 0 || selectedFilter == 3) && results.artists.isNotEmpty()) {
                item { SectionHeader("Artists") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(results.artists) { artist ->
                            ShelfCard(item = artist, onClick = { onOpenShelfItem(artist) })
                        }
                    }
                }
            }

            if ((selectedFilter == 0 || selectedFilter == 2) && results.albums.isNotEmpty()) {
                item { SectionHeader("Albums") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(results.albums) { album ->
                            ShelfCard(item = album, onClick = { onOpenShelfItem(album) })
                        }
                    }
                }
            }

            if ((selectedFilter == 0 || selectedFilter == 1) && results.songs.isNotEmpty()) {
                item { SectionHeader("Songs") }
                items(results.songs) { track ->
                    TrackListRow(
                        track = track,
                        isActive = track.id == activeTrackId,
                        isLiked = likedIds.contains(track.id),
                        onClick = { onPlayTrack(track, results.songs) },
                        onToggleLike = { onToggleLike(track) },
                        onMoreClick = { onTrackMore(track) }
                    )
                }
            }

            if (!hasResults && query.isNotBlank()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Press Search on keyboard", color = Color(0xFF71717A))
                    }
                }
            }
        }
    }
}
