package fm.cassette.nativeapp.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import fm.cassette.nativeapp.data.OfflineManager
import fm.cassette.nativeapp.data.RepeatMode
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
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val streamSource: String? = null,
    val errorMessage: String? = null
)

class PlayerController(
    private val context: Context,
    private val innerTube: YouTubeInnerTube,
    private val offlineManager: OfflineManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var triedFallbackForTrackId: String? = null
    private var playJob: Job? = null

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
                        handleTrackEnded()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val track = _state.value.currentTrack
                    if (track != null && triedFallbackForTrackId != track.id) {
                        triedFallbackForTrackId = track.id
                        scope.launch {
                            val fallback = innerTube.resolveAudioStreamUrl(
                                videoId = track.id,
                                title = track.title,
                                artist = track.artist,
                                skipYouTube = true
                            )
                            if (fallback != null) {
                                startStream(track, fallback.url, fallback.source)
                            } else {
                                _state.value = _state.value.copy(
                                    isLoading = false,
                                    errorMessage = "Playback failed: ${error.errorCodeName}"
                                )
                            }
                        }
                    } else {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            errorMessage = "Playback failed: ${error.errorCodeName}"
                        )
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

    private fun startStream(track: Track, url: String, source: String) {
        _state.value = _state.value.copy(streamSource = source, errorMessage = null)
        val mediaItem = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(url)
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
    }

    fun playTrack(track: Track, list: List<Track> = listOf(track)) {
        val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        triedFallbackForTrackId = null
        _state.value = _state.value.copy(
            currentTrack = track,
            queue = list,
            queueIndex = idx,
            isLoading = true,
            positionMs = 0L,
            durationMs = 0L,
            errorMessage = null,
            streamSource = null
        )
        playJob?.cancel()
        playJob = scope.launch {
            val offlineFile = offlineManager.getOfflineFile(track.id)
            if (offlineFile != null) {
                startStream(track, Uri.fromFile(offlineFile).toString(), "Offline")
                return@launch
            }
            val resolved = innerTube.resolveAudioStreamUrl(track.id, track.title, track.artist)
            if (resolved == null) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = "Could not load stream for \"${track.title}\""
                )
                return@launch
            }
            startStream(track, resolved.url, resolved.source)

            // If playing a single track, populate radio Up Next in background
            if (list.size <= 1) {
                val radio = innerTube.getUpNext(track.id)
                if (radio.isNotEmpty()) {
                    _state.value = _state.value.copy(queue = listOf(track) + radio)
                }
            }
        }
    }

    private fun handleTrackEnded() {
        val s = _state.value
        when {
            s.repeatMode == RepeatMode.ONE -> {
                seekTo(0L)
                mediaController?.play()
            }
            s.queue.isEmpty() -> Unit
            else -> playNext(fromEnded = true)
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

    fun playNext(fromEnded: Boolean = false) {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val nextIdx = if (s.shuffleEnabled && s.queue.size > 1) {
            val candidates = s.queue.indices.filter { it != s.queueIndex }
            candidates.random()
        } else {
            s.queueIndex + 1
        }
        if (nextIdx < s.queue.size) {
            playTrack(s.queue[nextIdx], s.queue)
        } else if (s.repeatMode == RepeatMode.ALL || !fromEnded && s.repeatMode == RepeatMode.ALL) {
            playTrack(s.queue[0], s.queue)
        }
    }

    fun playPrev() {
        val s = _state.value
        if (s.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prevIdx = s.queueIndex - 1
        if (prevIdx >= 0 && prevIdx < s.queue.size) {
            playTrack(s.queue[prevIdx], s.queue)
        } else if (s.repeatMode == RepeatMode.ALL && s.queue.isNotEmpty()) {
            playTrack(s.queue.last(), s.queue)
        } else {
            seekTo(0L)
        }
    }

    fun toggleShuffle() {
        _state.value = _state.value.copy(shuffleEnabled = !_state.value.shuffleEnabled)
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.value = _state.value.copy(repeatMode = next)
    }

    fun playNextInQueue(track: Track) {
        val s = _state.value
        if (s.currentTrack == null || s.queue.isEmpty()) {
            playTrack(track)
            return
        }
        val mutable = s.queue.toMutableList()
        val insertIdx = (s.queueIndex + 1).coerceAtMost(mutable.size)
        mutable.add(insertIdx, track)
        _state.value = s.copy(queue = mutable)
    }

    fun addToQueue(track: Track) {
        val s = _state.value
        if (s.currentTrack == null || s.queue.isEmpty()) {
            playTrack(track)
            return
        }
        _state.value = s.copy(queue = s.queue + track)
    }

    fun removeFromQueue(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices || index == s.queueIndex) return
        val mutable = s.queue.toMutableList()
        mutable.removeAt(index)
        val newIdx = if (index < s.queueIndex) s.queueIndex - 1 else s.queueIndex
        _state.value = s.copy(queue = mutable, queueIndex = newIdx)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val s = _state.value
        if (fromIndex !in s.queue.indices || toIndex !in s.queue.indices || fromIndex == toIndex) return
        val mutable = s.queue.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val currentId = s.currentTrack?.id
        val newIdx = if (currentId != null) mutable.indexOfFirst { it.id == currentId }.coerceAtLeast(0) else s.queueIndex
        _state.value = s.copy(queue = mutable, queueIndex = newIdx)
    }

    fun clearUpcomingQueue() {
        val s = _state.value
        val cur = s.currentTrack ?: return
        _state.value = s.copy(queue = listOf(cur), queueIndex = 0)
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun release() {
        playJob?.cancel()
        scope.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }
}
