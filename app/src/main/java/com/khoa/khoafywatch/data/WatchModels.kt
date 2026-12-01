package com.khoa.khoafywatch.data

data class WatchServerConfig(
    val url: String,
    val username: String,
    val password: String
) {
    val isValid: Boolean
        get() = url.isNotBlank() && username.isNotBlank() && password.isNotBlank()
}

data class WatchSettings(
    val maxBitRateKbps: Int = 256, // 256 kbps default for watch Wi-Fi/eSIM + compact offline storage
    val cacheMaxMb: Int = 256 // 128, 256 (default), or 512 MB
)

data class WatchSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverArtId: String? = null,
    val durationSec: Int = 0,
    val suffix: String = "",
    val bitRate: Int = 0
)

data class WatchPlaylist(
    val id: String,
    val name: String,
    val songCount: Int = 0,
    val coverArtId: String? = null
)

data class WatchAlbum(
    val id: String,
    val name: String,
    val artist: String = "",
    val songCount: Int = 0,
    val coverArtId: String? = null
)
