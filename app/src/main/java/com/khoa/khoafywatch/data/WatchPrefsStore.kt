package com.khoa.khoafywatch.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class WatchPrefsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("khoafy_watch_prefs", Context.MODE_PRIVATE)

    fun saveConfig(config: WatchServerConfig) {
        prefs.edit()
            .putString("url", config.url.trim().trimEnd('/'))
            .putString("username", config.username.trim())
            .putString("password", config.password)
            .apply()
    }

    fun loadConfig(): WatchServerConfig? {
        val url = prefs.getString("url", "") ?: ""
        val user = prefs.getString("username", "") ?: ""
        val pass = prefs.getString("password", "") ?: ""
        val cfg = WatchServerConfig(url, user, pass)
        return if (cfg.isValid) cfg else null
    }

    fun clearConfig() {
        prefs.edit().remove("url").remove("username").remove("password").apply()
    }

    fun saveSettings(settings: WatchSettings) {
        prefs.edit()
            .putInt("max_bitrate_kbps", settings.maxBitRateKbps)
            .putInt("cache_max_mb", settings.cacheMaxMb)
            .apply()
    }

    fun loadSettings(): WatchSettings {
        val br = prefs.getInt("max_bitrate_kbps", 256)
        val cm = prefs.getInt("cache_max_mb", 256).let { if (it in setOf(128, 256, 512)) it else 256 }
        return WatchSettings(maxBitRateKbps = br, cacheMaxMb = cm)
    }

    fun loadDownloadedSongs(): List<WatchSong> {
        val raw = prefs.getString("downloaded_songs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    add(
                        WatchSong(
                            id = id,
                            title = o.optString("title", ""),
                            artist = o.optString("artist", ""),
                            album = o.optString("album", ""),
                            coverArtId = o.optString("coverArtId").takeIf { it.isNotBlank() },
                            durationSec = o.optInt("durationSec", 0),
                            suffix = o.optString("suffix", ""),
                            bitRate = o.optInt("bitRate", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDownloadedSong(song: WatchSong) {
        val current = loadDownloadedSongs().toMutableList()
        current.removeAll { it.id == song.id }
        current.add(0, song)
        persistDownloadedList(current)
    }

    fun removeDownloadedSong(songId: String) {
        val updated = loadDownloadedSongs().filterNot { it.id == songId }
        persistDownloadedList(updated)
    }

    fun clearDownloadedSongs() {
        prefs.edit().remove("downloaded_songs_json").apply()
    }

    private fun persistDownloadedList(list: List<WatchSong>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("artist", s.artist)
                put("album", s.album)
                put("coverArtId", s.coverArtId ?: "")
                put("durationSec", s.durationSec)
                put("suffix", s.suffix)
                put("bitRate", s.bitRate)
            })
        }
        prefs.edit().putString("downloaded_songs_json", arr.toString()).apply()
    }
}
