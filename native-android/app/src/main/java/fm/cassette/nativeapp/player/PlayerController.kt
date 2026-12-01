package fm.cassette.nativeapp.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import fm.cassette.nativeapp.data.Track
import fm.cassette.nativeapp.data.YouTubeInnerTube
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

class PlayerController(
    private val context: Context,
    private val innerTube: YouTubeInnerTube
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync()
        controllerFuture?.addListener({
            val ctrl = controllerFuture?.get() ?: return@addListener
            mediaController = ctrl
            ctrl.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.value = _state.value.copy(isPlaying = isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    val loading = playbackState == Player.STATE_BUFFERING
                    _state.value = _state.value.copy(
                        isLoading = loading,
                        durationMs = ctrl.duration.coerceAtLeast(0L)
                    )
                    if (playbackState == Player.STATE_ENDED) {
                        playNext()
                    }
                }
            })
        }, MoreExecutors.directExecutor())

        // Position ticker
        scope.launch {
            while (isActive) {
                mediaController?.let { ctrl ->
                    if (ctrl.isPlaying) {
                        _state.value = _state.value.copy(
                            positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                            durationMs = ctrl.duration.coerceAtLeast(0L)
                        )
                    }
                }
                delay(500)
            }
        }
    }

    fun playTrack(track: Track, list: List<Track> = listOf(track)) {
        val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        _state.value = _state.value.copy(
            currentTrack = track,
            queue = list,
            queueIndex = idx,
            isLoading = true,
            positionMs = 0L
        )
        scope.launch {
            val streamUrl = innerTube.resolveAudioStreamUrl(track.id)
            if (streamUrl == null) {
                _state.value = _state.value.copy(isLoading = false)
                return@launch
            }
            val mediaItem = MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(streamUrl)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(Uri.parse(track.thumbnail))
                        .build()
                )
                .build()

            mediaController?.apply {
                setMediaItem(mediaItem)
                prepare()
                play()
            }

            // If playing a single track, populate radio Up Next in background
            if (list.size <= 1) {
                val radio = innerTube.getUpNext(track.id)
                if (radio.isNotEmpty()) {
                    _state.value = _state.value.copy(queue = listOf(track) + radio)
                }
            }
        }
    }

    fun togglePlayPause() {
        val ctrl = mediaController ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    fun seekTo(ms: Long) {
        mediaController?.seekTo(ms)
        _state.value = _state.value.copy(positionMs = ms)
    }

    fun playNext() {
        val s = _state.value
        val nextIdx = s.queueIndex + 1
        if (nextIdx < s.queue.size) {
            playTrack(s.queue[nextIdx], s.queue)
        }
    }

    fun playPrev() {
        val s = _state.value
        val prevIdx = s.queueIndex - 1
        if (prevIdx >= 0 && prevIdx < s.queue.size) {
            playTrack(s.queue[prevIdx], s.queue)
        } else {
            seekTo(0L)
        }
    }

    fun release() {
        scope.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }
}
