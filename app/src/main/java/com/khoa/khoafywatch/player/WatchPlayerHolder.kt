package com.khoa.khoafywatch.player

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.khoa.khoafywatch.data.WatchPrefsStore
import com.khoa.khoafywatch.data.WatchSettings
import com.khoa.khoafywatch.data.WatchSong
import com.khoa.khoafywatch.data.WatchSubsonicClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

data class WatchPlaybackState(
    val currentSong: WatchSong? = null,
    val queue: List<WatchSong> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val settings: WatchSettings = WatchSettings(),
    val downloadedSongs: List<WatchSong> = emptyList(),
    val downloadingIds: Set<String> = emptySet(),
    val starredIds: Set<String> = emptySet()
)

class WatchPlayerHolder private constructor(
    private val context: Context,
    private val prefs: WatchPrefsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private val queueSongs = mutableListOf<WatchSong>()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(
        WatchPlaybackState(
            settings = prefs.loadSettings(),
            downloadedSongs = prefs.loadDownloadedSongs()
        )
    )
    val state: StateFlow<WatchPlaybackState> = _state.asStateFlow()

    init {
        scope.launch { connectController() }
        scope.launch {
            while (true) {
                val c = controller
                if (c != null) {
                    val idx = c.currentMediaItemIndex
                    val song = queueSongs.getOrNull(idx) ?: _state.value.currentSong
                    val dur = c.duration.takeIf { it > 0L } ?: ((song?.durationSec ?: 0) * 1000L)
                    _state.value = _state.value.copy(
                        currentSong = song,
                        currentIndex = idx,
                        isPlaying = c.isPlaying,
                        positionMs = c.currentPosition.coerceAtLeast(0L),
                        durationMs = dur.coerceAtLeast(0L)
                    )
                }
                delay(500)
            }
        }
    }

    private suspend fun connectController() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, WatchPlaybackService::class.java))
        runCatching {
            val ctrl = MediaController.Builder(context, token).buildAsync().await()
            ctrl.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.value = _state.value.copy(isPlaying = isPlaying)
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val idx = ctrl.currentMediaItemIndex
                    val s = queueSongs.getOrNull(idx)
                    if (s != null) {
                        _state.value = _state.value.copy(
                            currentSong = s,
                            currentIndex = idx,
                            durationMs = (s.durationSec * 1000L).coerceAtLeast(0L)
                        )
                    }
                }
            })
            controller = ctrl
        }
    }

    fun playQueue(client: WatchSubsonicClient, songs: List<WatchSong>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, songs.lastIndex)
        queueSongs.clear()
        queueSongs.addAll(songs)
        val bitrate = _state.value.settings.maxBitRateKbps

        _state.value = _state.value.copy(
            queue = songs,
            currentSong = songs[safeIdx],
            currentIndex = safeIdx,
            durationMs = (songs[safeIdx].durationSec * 1000L).coerceAtLeast(0L)
        )

        scope.launch {
            connectController()
            val c = controller ?: return@launch
            val items = songs.map { s ->
                val artUrl = client.getCoverArtUrl(s.coverArtId, 300)
                val meta = MediaMetadata.Builder()
                    .setTitle(s.title)
                    .setArtist(s.artist)
                    .setAlbumTitle(s.album.ifBlank { s.artist })
                    .apply { if (!artUrl.isNullOrBlank()) setArtworkUri(Uri.parse(artUrl)) }
                    .build()
                MediaItem.Builder()
                    .setMediaId(s.id)
                    .setUri(client.getStreamUrl(s.id, bitrate))
                    .setCustomCacheKey(WatchCacheManager.cacheKey(s.id, bitrate))
                    .setMediaMetadata(meta)
                    .build()
            }
            c.setMediaItems(items, safeIdx, 0L)
            c.prepare()
            c.play()
        }
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        val c = controller ?: return
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
    }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 3500L) {
            c.seekTo(0L)
        } else if (c.hasPreviousMediaItem()) {
            c.seekToPreviousMediaItem()
        }
    }

    fun adjustVolume(stepUp: Boolean) {
        val dir = if (stepUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        }
    }

    fun updateStarredIds(ids: Set<String>) {
        _state.value = _state.value.copy(starredIds = ids)
    }

    fun toggleStar(client: WatchSubsonicClient, song: WatchSong) {
        val currentlyStarred = song.id in _state.value.starredIds
        val nextSet = if (currentlyStarred) _state.value.starredIds - song.id else _state.value.starredIds + song.id
        _state.value = _state.value.copy(starredIds = nextSet)
        scope.launch {
            if (currentlyStarred) client.unstarSong(song.id) else client.starSong(song.id)
        }
    }

    fun downloadSong(client: WatchSubsonicClient, song: WatchSong) {
        if (song.id in _state.value.downloadingIds) return
        val bitrate = _state.value.settings.maxBitRateKbps
        _state.value = _state.value.copy(downloadingIds = _state.value.downloadingIds + song.id)
        scope.launch {
            val ok = WatchCacheManager.downloadFullTrack(
                context = context,
                streamUrl = client.getStreamUrl(song.id, bitrate),
                key = WatchCacheManager.cacheKey(song.id, bitrate)
            )
            if (ok) {
                prefs.saveDownloadedSong(song)
            }
            _state.value = _state.value.copy(
                downloadingIds = _state.value.downloadingIds - song.id,
                downloadedSongs = prefs.loadDownloadedSongs()
            )
        }
    }

    fun downloadAll(client: WatchSubsonicClient, songs: List<WatchSong>) {
        scope.launch {
            val bitrate = _state.value.settings.maxBitRateKbps
            val existing = prefs.loadDownloadedSongs().map { it.id }.toSet()
            for (s in songs) {
                if (s.id in existing) continue
                _state.value = _state.value.copy(downloadingIds = _state.value.downloadingIds + s.id)
                val ok = WatchCacheManager.downloadFullTrack(
                    context = context,
                    streamUrl = client.getStreamUrl(s.id, bitrate),
                    key = WatchCacheManager.cacheKey(s.id, bitrate)
                )
                if (ok) prefs.saveDownloadedSong(s)
                _state.value = _state.value.copy(
                    downloadingIds = _state.value.downloadingIds - s.id,
                    downloadedSongs = prefs.loadDownloadedSongs()
                )
            }
        }
    }

    fun removeDownloaded(songId: String) {
        prefs.removeDownloadedSong(songId)
        _state.value = _state.value.copy(downloadedSongs = prefs.loadDownloadedSongs())
    }

    fun updateSettings(newSettings: WatchSettings) {
        prefs.saveSettings(newSettings)
        _state.value = _state.value.copy(settings = newSettings)
    }

    fun clearCache() {
        WatchCacheManager.clearCache(context)
        prefs.clearDownloadedSongs()
        _state.value = _state.value.copy(downloadedSongs = emptyList())
    }

    fun stopAndClear() {
        controller?.stop()
        queueSongs.clear()
        _state.value = _state.value.copy(currentSong = null, queue = emptyList(), currentIndex = -1, isPlaying = false)
    }

    companion object {
        @Volatile
        private var instance: WatchPlayerHolder? = null

        fun getInstance(context: Context, prefs: WatchPrefsStore): WatchPlayerHolder {
            return instance ?: synchronized(this) {
                instance ?: WatchPlayerHolder(context.applicationContext, prefs).also { instance = it }
            }
        }
    }
}
