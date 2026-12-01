package com.khoa.khoafywatch.data

import com.khoa.khoafywatch.player.WatchCacheManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

class WatchSubsonicClient(val config: WatchServerConfig) {

    private val http = WatchCacheManager.sharedOkHttpClient
    private val sessionSalt = UUID.randomUUID().toString().replace("-", "").take(10)
    private val sessionToken = md5(config.password + sessionSalt)

    private fun md5(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun buildUrl(endpoint: String, params: Map<String, String> = emptyMap()): String {
        val base = config.url.trim().trimEnd('/')
        val all = linkedMapOf(
            "u" to config.username,
            "t" to sessionToken,
            "s" to sessionSalt,
            "v" to "1.16.1",
            "c" to "KhoaFyWatch",
            "f" to "json"
        )
        all.putAll(params)
        val qs = all.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        return "$base/rest/$endpoint?$qs"
    }

    fun getCoverArtUrl(coverArtId: String?, size: Int = 240): String? {
        if (coverArtId.isNullOrBlank()) return null
        return buildUrl("getCoverArt.view", mapOf("id" to coverArtId, "size" to size.toString()))
    }

    fun getStreamUrl(songId: String, maxBitRateKbps: Int): String {
        val params = mutableMapOf("id" to songId)
        if (maxBitRateKbps > 0) {
            params["maxBitRate"] = maxBitRateKbps.toString()
        }
        return buildUrl("stream.view", params)
    }

    private suspend fun getJson(endpoint: String, params: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(buildUrl(endpoint, params))
                .header("User-Agent", "KhoaFyWatch/1.0 (Android)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val sub = JSONObject(body).optJSONObject("subsonic-response")
                    ?: error("Invalid Subsonic response")
                if (sub.optString("status") != "ok") {
                    val msg = sub.optJSONObject("error")?.optString("message") ?: "Server error"
                    error(msg)
                }
                sub
            }
        }

    suspend fun ping(): Result<Unit> = runCatching {
        getJson("ping.view")
        Unit
    }

    suspend fun getPlaylists(): List<WatchPlaylist> = runCatching {
        val arr = getJson("getPlaylists.view")
            .optJSONObject("playlists")
            ?.optJSONArray("playlist")
        parsePlaylists(arr)
    }.getOrDefault(emptyList())

    suspend fun getPlaylistSongs(playlistId: String): List<WatchSong> = runCatching {
        val arr = getJson("getPlaylist.view", mapOf("id" to playlistId))
            .optJSONObject("playlist")
            ?.optJSONArray("entry")
        parseSongs(arr)
    }.getOrDefault(emptyList())

    suspend fun getStarredSongs(): List<WatchSong> = runCatching {
        val arr = getJson("getStarred2.view")
            .optJSONObject("starred2")
            ?.optJSONArray("song")
        parseSongs(arr)
    }.getOrDefault(emptyList())

    suspend fun getRandomSongs(size: Int = 30): List<WatchSong> = runCatching {
        val arr = getJson("getRandomSongs.view", mapOf("size" to size.toString()))
            .optJSONObject("randomSongs")
            ?.optJSONArray("song")
        parseSongs(arr)
    }.getOrDefault(emptyList())

    suspend fun getNewestAlbums(size: Int = 25): List<WatchAlbum> = runCatching {
        val arr = getJson("getAlbumList2.view", mapOf("type" to "newest", "size" to size.toString()))
            .optJSONObject("albumList2")
            ?.optJSONArray("album")
        parseAlbums(arr)
    }.getOrDefault(emptyList())

    suspend fun getAlbumSongs(albumId: String): List<WatchSong> = runCatching {
        val arr = getJson("getAlbum.view", mapOf("id" to albumId))
            .optJSONObject("album")
            ?.optJSONArray("song")
        parseSongs(arr)
    }.getOrDefault(emptyList())

    suspend fun searchSongs(query: String): List<WatchSong> = runCatching {
        val q = query.trim()
        if (q.isBlank()) return@runCatching emptyList()
        val arr = getJson(
            "search3.view",
            mapOf("query" to q, "songCount" to "30", "albumCount" to "0", "artistCount" to "0")
        ).optJSONObject("searchResult3")?.optJSONArray("song")
        parseSongs(arr)
    }.getOrDefault(emptyList())

    suspend fun starSong(songId: String): Boolean = runCatching {
        getJson("star.view", mapOf("id" to songId))
        true
    }.getOrDefault(false)

    suspend fun unstarSong(songId: String): Boolean = runCatching {
        getJson("unstar.view", mapOf("id" to songId))
        true
    }.getOrDefault(false)

    private fun stripHddPrefix(raw: String): String =
        raw.replace(Regex("^\\s*\\[HDD\\]\\s*", RegexOption.IGNORE_CASE), "").trim()

    private fun parseSongs(arr: JSONArray?): List<WatchSong> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                add(
                    WatchSong(
                        id = id,
                        title = stripHddPrefix(o.optString("title", "Unknown")),
                        artist = o.optString("artist", "Unknown Artist"),
                        album = stripHddPrefix(o.optString("album", "")),
                        coverArtId = o.optString("coverArt").takeIf { it.isNotBlank() },
                        durationSec = o.optInt("duration", 0),
                        suffix = o.optString("suffix", ""),
                        bitRate = o.optInt("bitRate", 0)
                    )
                )
            }
        }
    }

    private fun parsePlaylists(arr: JSONArray?): List<WatchPlaylist> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                add(
                    WatchPlaylist(
                        id = id,
                        name = o.optString("name", "Playlist"),
                        songCount = o.optInt("songCount", 0),
                        coverArtId = o.optString("coverArt").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }

    private fun parseAlbums(arr: JSONArray?): List<WatchAlbum> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                add(
                    WatchAlbum(
                        id = id,
                        name = stripHddPrefix(o.optString("name", o.optString("title", "Album"))),
                        artist = o.optString("artist", ""),
                        songCount = o.optInt("songCount", 0),
                        coverArtId = o.optString("coverArt").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }
}
