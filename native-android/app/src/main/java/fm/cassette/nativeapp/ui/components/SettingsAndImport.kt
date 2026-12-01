package fm.cassette.nativeapp.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.data.YouTubeInnerTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    dynamicThemeEnabled: Boolean,
    offlineCount: Int,
    offlineSizeMb: String,
    onToggleDynamicTheme: (Boolean) -> Unit,
    onOpenImporter: () -> Unit,
    onClearOffline: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141418),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text("Settings", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dynamic Cover Theme", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Match background glow to album art", color = Color(0xFF71717A), fontSize = 12.sp)
                }
                Switch(
                    checked = dynamicThemeEnabled,
                    onCheckedChange = onToggleDynamicTheme,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = Color.White
                    )
                )
            }

            HorizontalDivider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline Downloads", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("$offlineCount tracks ($offlineSizeMb)", color = Color(0xFF71717A), fontSize = 12.sp)
                }
                TextButton(
                    onClick = onClearOffline,
                    enabled = offlineCount > 0
                ) {
                    Text("Clear", color = if (offlineCount > 0) Color(0xFFFCA5A5) else Color(0xFF52525B))
                }
            }

            HorizontalDivider(color = Color(0xFF27272A), modifier = Modifier.padding(vertical = 16.dp))

            Button(
                onClick = {
                    onDismiss()
                    onOpenImporter()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text("Import YouTube / Spotify Playlist", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun ImportPlaylistDialog(
    innerTube: YouTubeInnerTube,
    onImported: (name: String, tracks: List<Track>) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        containerColor = Color(0xFF141418),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Import Playlist", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "Paste a YouTube Music or Spotify playlist URL",
                    color = Color(0xFFA1A1AA),
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it; statusText = null },
                    placeholder = { Text("https://open.spotify.com/playlist/...", color = Color(0xFF71717A)) },
                    singleLine = true,
                    enabled = !loading,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color(0xFF27272A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                if (statusText != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(statusText!!, color = Color(0xFFA1A1AA), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !loading && urlInput.isNotBlank(),
                onClick = {
                    scope.launch {
                        loading = true
                        statusText = "Importing..."
                        val result = importPlaylistFromUrl(urlInput.trim(), innerTube)
                        loading = false
                        if (result != null && result.second.isNotEmpty()) {
                            onImported(result.first, result.second)
                            onDismiss()
                        } else {
                            statusText = "Could not import tracks from that link"
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            ) {
                if (loading) {
                    CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Text("Import", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !loading, onClick = onDismiss) {
                Text("Cancel", color = Color(0xFFA1A1AA))
            }
        }
    )
}

private suspend fun importPlaylistFromUrl(
    rawUrl: String,
    innerTube: YouTubeInnerTube
): Pair<String, List<Track>>? {
    // 1. YouTube / YouTube Music playlist URL (?list=...)
    val ytListMatch = Regex("[?&]list=([a-zA-Z0-9_-]+)").find(rawUrl)
    if (ytListMatch != null) {
        val listId = ytListMatch.groupValues[1]
        val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
        val detail = innerTube.getAlbumOrPlaylist(browseId)
        if (detail != null && detail.tracks.isNotEmpty()) {
            return detail.title.ifBlank { "Imported Playlist" } to detail.tracks
        }
    }

    // 2. Spotify public playlist page scrape (og:title + track/artist meta)
    if (rawUrl.contains("spotify.com/playlist/")) {
        val html = withContext(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            } catch (_: Exception) {
                null
            }
        } ?: return null

        val title = Regex("<meta property=\"og:title\" content=\"([^\"]+)\"")
            .find(html)?.groupValues?.getOrNull(1)?.ifBlank { "Spotify Import" } ?: "Spotify Import"
        val trackMatches = Regex("<meta name=\"music:song\" content=\"[^\"]+\"/>|<title>([^<]+)</title>")
            .findAll(html).toList()
        // Fallback: extract track names from Spotify embed / aria-label or meta description
        val desc = Regex("<meta property=\"og:description\" content=\"([^\"]+)\"")
            .find(html)?.groupValues?.getOrNull(1).orEmpty()
        val queries = Regex("aria-label=\"([^\"]+)\"").findAll(html)
            .map { it.groupValues[1] }
            .filter { it.length in 3..80 && !it.contains("Spotify") }
            .distinct()
            .take(15)
            .toList()

        val tracks = mutableListOf<Track>()
        for (q in queries) {
            val res = innerTube.search(q)
            res.songs.firstOrNull()?.let { tracks.add(it) }
        }
        if (tracks.isEmpty() && desc.isNotBlank()) {
            val res = innerTube.search(title)
            tracks.addAll(res.songs.take(10))
        }
        if (tracks.isNotEmpty()) return title to tracks
        @Suppress("UNUSED_VARIABLE")
        val unused = trackMatches
    }

    return null
}
