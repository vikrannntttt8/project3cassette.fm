package fm.cassette.nativeapp.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import fm.cassette.nativeapp.data.LyricsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

/**
 * Extracts a subtle dominant accent color from the track artwork URL.
 */
@Composable
fun rememberDynamicAccentColor(imageUrl: String?): Color {
    val context = LocalContext.current
    var accent by remember { mutableStateOf(Color(0xFF27272A)) }

    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            accent = Color(0xFF27272A)
            return@LaunchedEffect
        }
        accent = extractAccentColor(context, imageUrl) ?: Color(0xFF27272A)
    }
    return accent
}

private suspend fun extractAccentColor(context: Context, url: String): Color? = withContext(Dispatchers.IO) {
    try {
        val loader = ImageLoader(context)
        val req = ImageRequest.Builder(context)
            .data(url)
            .allowHardware(false)
            .size(32)
            .build()
        val result = (loader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable ?: return@withContext null
        val bmp: Bitmap = result.bitmap
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        for (x in 0 until bmp.width step 2) {
            for (y in 0 until bmp.height step 2) {
                val px = bmp.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                // Skip near-black / near-white pixels for richer tint
                val maxC = maxOf(r, g, b)
                val minC = minOf(r, g, b)
                if (maxC > 40 && minC < 220) {
                    rSum += r; gSum += g; bSum += b; count++
                }
            }
        }
        if (count == 0L) return@withContext null
        Color(
            red = (rSum / count).toInt().coerceIn(30, 235),
            green = (gSum / count).toInt().coerceIn(30, 235),
            blue = (bSum / count).toInt().coerceIn(30, 235)
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
fun CassetteDeckVisual(
    title: String,
    artist: String,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "cassette")
    val reelAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reel"
    )
    val vuPulse by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vu"
    )
    val activeAngle = if (isPlaying) reelAngle else 0f
    val leftNeedle = if (isPlaying) vuPulse else 0.08f
    val rightNeedle = if (isPlaying) (1.05f - vuPulse).coerceIn(0.15f, 0.9f) else 0.08f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF111114))
            .border(1.dp, Color(0xFF27272A), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Cassette Shell
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1A1A1F))
                .border(1.dp, Color(0xFF2E2E36), RoundedCornerShape(12.dp))
                .padding(14.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                // Label Strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(accentColor.copy(alpha = 0.25f))
                        .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "TYPE II · CHROME · 90 MIN",
                        color = Color(0xFFA1A1AA),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = artist,
                        color = Color(0xFFD4D4D8),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Tape Window + Spinning Reels
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    drawRoundRect(
                        color = Color(0xFF0A0A0D),
                        topLeft = Offset(w * 0.08f, h * 0.12f),
                        size = Size(w * 0.84f, h * 0.76f),
                        cornerRadius = CornerRadius(24f, 24f)
                    )
                    val leftCenter = Offset(w * 0.28f, h * 0.5f)
                    val rightCenter = Offset(w * 0.72f, h * 0.5f)
                    val rOuter = h * 0.28f

                    for (center in listOf(leftCenter, rightCenter)) {
                        drawCircle(color = Color(0xFF27272A), radius = rOuter * 1.15f, center = center)
                        drawCircle(color = Color(0xFFE4E4E7), radius = rOuter, center = center, style = Stroke(width = 4f))
                        rotate(activeAngle, pivot = center) {
                            for (spoke in 0..2) {
                                val rad = Math.toRadians((spoke * 120).toDouble())
                                val dx = (cos(rad) * rOuter * 0.8f).toFloat()
                                val dy = (sin(rad) * rOuter * 0.8f).toFloat()
                                drawLine(
                                    color = Color(0xFFA1A1AA),
                                    start = center,
                                    end = Offset(center.x + dx, center.y + dy),
                                    strokeWidth = 4f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                        drawCircle(color = Color(0xFF09090B), radius = rOuter * 0.35f, center = center)
                    }
                }

                // Bottom Trapezoid Bridge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF0E0E11))
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Dual Analog VU Meters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VuMeterGauge("VU L", leftNeedle, accentColor, Modifier.weight(1f))
            VuMeterGauge("VU R", rightNeedle, accentColor, Modifier.weight(1f))
        }
    }
}

@Composable
private fun VuMeterGauge(
    label: String,
    level: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF18181D))
            .border(1.dp, Color(0xFF27272A), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            val pivot = Offset(size.width / 2f, size.height * 0.95f)
            val radius = size.height * 0.82f
            drawArc(
                color = Color(0xFF3F3F46),
                startAngle = 210f,
                sweepAngle = 120f,
                useCenter = false,
                topLeft = Offset(pivot.x - radius, pivot.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = 3f)
            )
            // Red peak zone
            drawArc(
                color = Color(0xFFEF4444),
                startAngle = 300f,
                sweepAngle = 30f,
                useCenter = false,
                topLeft = Offset(pivot.x - radius, pivot.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = 4f)
            )
            val angleDeg = 210f + (level.coerceIn(0f, 1f) * 120f)
            val rad = Math.toRadians(angleDeg.toDouble())
            val tip = Offset(
                x = pivot.x + (cos(rad) * radius * 0.92f).toFloat(),
                y = pivot.y + (sin(rad) * radius * 0.92f).toFloat()
            )
            drawLine(
                color = accentColor.copy(alpha = 0.95f),
                start = pivot,
                end = tip,
                strokeWidth = 3.5f,
                cap = StrokeCap.Round
            )
        }
        Text(
            text = label,
            color = Color(0xFF71717A),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun SyncedLyricsPanel(
    lyrics: LyricsResult,
    loading: Boolean,
    positionMs: Long,
    onSeekToMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (loading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
        return
    }

    if (lyrics.synced.isEmpty() && lyrics.plain.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No lyrics found for this track", color = Color(0xFF71717A), fontSize = 14.sp)
        }
        return
    }

    if (lyrics.synced.isNotEmpty()) {
        val activeIndex = remember(positionMs, lyrics.synced) {
            var idx = 0
            for (i in lyrics.synced.indices) {
                if (lyrics.synced[i].timeMs <= positionMs + 250L) idx = i else break
            }
            idx
        }
        val listState = rememberLazyListState()
        LaunchedEffect(activeIndex) {
            if (activeIndex >= 0) {
                listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
            }
        }
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(lyrics.synced) { idx, line ->
                val isCurrent = idx == activeIndex
                Text(
                    text = line.text,
                    color = if (isCurrent) Color.White else Color(0xFF71717A),
                    fontSize = if (isCurrent) 20.sp else 16.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Start,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSeekToMs(line.timeMs) }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(lyrics.plain) { _, line ->
                Text(
                    text = line,
                    color = Color(0xFFD4D4D8),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
