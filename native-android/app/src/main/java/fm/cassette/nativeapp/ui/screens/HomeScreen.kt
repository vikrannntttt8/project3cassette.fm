package fm.cassette.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import fm.cassette.nativeapp.data.HomeFeed
import fm.cassette.nativeapp.data.ShelfItem
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.ui.components.TrackListRow

@Composable
fun HomeScreen(
    feed: HomeFeed,
    recentlyPlayed: List<Track>,
    loading: Boolean,
    activeTrackId: String?,
    likedIds: Set<String>,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenShelfItem: (ShelfItem) -> Unit
) {
    if (loading && feed.quickPicks.isEmpty() && recentlyPlayed.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 140.dp)
    ) {
        if (recentlyPlayed.isNotEmpty()) {
            item {
                SectionHeader("Quick Replay")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(recentlyPlayed.take(12)) { track ->
                        Column(
                            modifier = Modifier
                                .width(126.dp)
                                .clickable { onPlayTrack(track, recentlyPlayed) }
                        ) {
                            AsyncImage(
                                model = track.thumbnail,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(126.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF141418))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = track.title,
                                color = if (track.id == activeTrackId) Color.White else Color(0xFFF4F4F5),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = Color(0xFF71717A),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        if (feed.listenAgain.isNotEmpty()) {
            item {
                SectionHeader("Listen Again")
            }
            items(feed.listenAgain.take(6)) { track ->
                TrackListRow(
                    track = track,
                    isActive = track.id == activeTrackId,
                    isLiked = likedIds.contains(track.id),
                    onClick = { onPlayTrack(track, feed.listenAgain) },
                    onToggleLike = { onToggleLike(track) },
                    onMoreClick = { onTrackMore(track) }
                )
            }
        }

        if (feed.quickPicks.isNotEmpty()) {
            item {
                SectionHeader("Quick Picks")
            }
            items(feed.quickPicks.take(12)) { track ->
                TrackListRow(
                    track = track,
                    isActive = track.id == activeTrackId,
                    isLiked = likedIds.contains(track.id),
                    onClick = { onPlayTrack(track, feed.quickPicks) },
                    onToggleLike = { onToggleLike(track) },
                    onMoreClick = { onTrackMore(track) }
                )
            }
        }

        items(feed.shelves) { (title, list) ->
            SectionHeader(title)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(list) { item ->
                    ShelfCard(item = item, onClick = { onOpenShelfItem(item) })
                }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        color = Color.White,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
fun ShelfCard(item: ShelfItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(142.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.thumbnail,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(142.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF141418))
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (item.subtitle.isNotBlank()) {
            Text(
                text = item.subtitle,
                color = Color(0xFF71717A),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
