package com.khoa.khoafywatch.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.khoa.khoafywatch.WatchRotaryBus
import com.khoa.khoafywatch.data.*
import com.khoa.khoafywatch.player.WatchCacheManager
import com.khoa.khoafywatch.player.WatchPlaybackState
import com.khoa.khoafywatch.player.WatchPlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val WatchBlack = Color(0xFF000000)
private val WatchCard = Color(0xFF141B20)
private val WatchCardAlt = Color(0xFF1C272E)
private val WatchAccent = Color(0xFF26C6DA)
private val WatchText = Color(0xFFF3F7F9)
private val WatchSubText = Color(0xFF9EB0BC)

private enum class WatchRoute {
    HOME,
    NOW_PLAYING,
    OFFLINE,
    LIKED,
    PLAYLISTS,
    ALBUMS,
    SONG_LIST,
    SEARCH,
    SETTINGS
}

@Composable
fun KhoaFyWatchRoot(
    prefs: WatchPrefsStore,
    player: WatchPlayerHolder,
    adbLoginConfigFlow: StateFlow<WatchServerConfig?>
) {
    var config by remember { mutableStateOf(prefs.loadConfig()) }
    val adbCfg by adbLoginConfigFlow.collectAsState()

    LaunchedEffect(adbCfg) {
        val incoming = adbCfg ?: return@LaunchedEffect
        val client = WatchSubsonicClient(incoming)
        if (client.ping().isSuccess) {
            prefs.saveConfig(incoming)
            config = incoming
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = WatchAccent,
            background = WatchBlack,
            surface = WatchCard,
            onPrimary = Color.Black,
            onBackground = WatchText,
            onSurface = WatchText
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WatchBlack)
        ) {
            val activeCfg = config
            if (activeCfg == null) {
                FastPairingLoginScreen(
                    onLoggedIn = { newCfg ->
                        prefs.saveConfig(newCfg)
                        config = newCfg
                    }
                )
            } else {
                val client = remember(activeCfg) { WatchSubsonicClient(activeCfg) }
                WatchMainShell(
                    client = client,
                    player = player,
                    onLogout = {
                        player.stopAndClear()
                        prefs.clearConfig()
                        config = null
                    }
                )
            }
        }
    }
}

@Composable
private fun FastPairingLoginScreen(
    onLoggedIn: (WatchServerConfig) -> Unit
) {
    val scope = rememberCoroutineScope()
    var manualMode by remember { mutableStateOf(false) }
    var shortAddr by remember { mutableStateOf<String?>(null) }
    var pinCode by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusMsg by remember { mutableStateOf("Đang khởi tạo ghép nối Wi-Fi...") }
    var refreshNonce by remember { mutableStateOf(0) }

    var urlInput by remember { mutableStateOf("") }
    var userInput by remember { mutableStateOf("") }
    var passInput by remember { mutableStateOf("") }
    var manualLoading by remember { mutableStateOf(false) }
    var manualError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(manualMode, refreshNonce) {
        if (manualMode) {
            onDispose {}
        } else {
            val server = WatchPairingServer(scope) { cfg ->
                val testClient = WatchSubsonicClient(cfg)
                val res = testClient.ping()
                if (res.isSuccess) {
                    withContext(Dispatchers.Main) {
                        onLoggedIn(cfg)
                    }
                }
                res
            }
            val startedUrl = server.start()
            pinCode = server.pin
            shortAddr = server.shortAddress()
            if (startedUrl != null) {
                statusMsg = "Quét mã QR bằng điện thoại"
                scope.launch(Dispatchers.Default) {
                    qrBitmap = WatchPairingServer.generateQrBitmap(startedUrl, 280)
                }
            } else {
                statusMsg = "Chưa có Wi-Fi trên đồng hồ"
                qrBitmap = null
            }
            onDispose {
                server.stop()
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta ->
            listState.dispatchRawDelta(delta * 48f)
        }
    }

    if (!manualMode) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    "KhoaFy Watch",
                    color = WatchAccent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            item {
                Text(
                    statusMsg,
                    color = WatchText,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            }
            if (qrBitmap != null) {
                item {
                    Box(
                        modifier = Modifier
                            .size(132.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "QR Pairing",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            shortAddr ?: "",
                            color = WatchAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "PIN: $pinCode",
                            color = WatchSubText,
                            fontSize = 11.sp
                        )
                    }
                }
            } else {
                item {
                    Button(
                        onClick = { refreshNonce++ },
                        colors = ButtonDefaults.buttonColors(containerColor = WatchCardAlt),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Thử lại Wi-Fi", color = WatchText, fontSize = 12.sp)
                    }
                }
            }
            item {
                TextButton(onClick = { manualMode = true }) {
                    Text("Hoặc nhập tay", color = WatchSubText, fontSize = 11.sp)
                }
            }
        }
    } else {
        BackHandler { manualMode = false }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("Đăng nhập thủ công", color = WatchAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            item {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("https://nhac...", fontSize = 11.sp) },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    placeholder = { Text("Username", fontSize = 11.sp) },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = passInput,
                    onValueChange = { passInput = it },
                    placeholder = { Text("Password", fontSize = 11.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (manualError != null) {
                item {
                    Text(manualError!!, color = Color(0xFFFF8A80), fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            }
            item {
                Button(
                    enabled = !manualLoading && urlInput.isNotBlank() && userInput.isNotBlank() && passInput.isNotBlank(),
                    onClick = {
                        manualLoading = true
                        manualError = null
                        val norm = if (urlInput.trim().startsWith("http", true)) urlInput.trim() else "https://${urlInput.trim()}"
                        val cfg = WatchServerConfig(norm.trimEnd('/'), userInput.trim(), passInput)
                        scope.launch {
                            val res = WatchSubsonicClient(cfg).ping()
                            manualLoading = false
                            if (res.isSuccess) {
                                onLoggedIn(cfg)
                            } else {
                                manualError = res.exceptionOrNull()?.message ?: "Lỗi kết nối"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WatchAccent),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (manualLoading) "Đang kết nối..." else "Đăng nhập", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            item {
                TextButton(onClick = { manualMode = false }) {
                    Text("Quay lại mã QR", color = WatchSubText, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun WatchMainShell(
    client: WatchSubsonicClient,
    player: WatchPlayerHolder,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val state by player.state.collectAsState()

    var route by remember { mutableStateOf(WatchRoute.HOME) }
    var previousRoute by remember { mutableStateOf(WatchRoute.HOME) }
    var autoStartVoiceSearch by remember { mutableStateOf(false) }

    var playlists by remember { mutableStateOf<List<WatchPlaylist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<WatchAlbum>>(emptyList()) }
    var likedSongs by remember { mutableStateOf<List<WatchSong>>(emptyList()) }
    var activeListTitle by remember { mutableStateOf("") }
    var activeListSongs by remember { mutableStateOf<List<WatchSong>>(emptyList()) }
    var loadingList by remember { mutableStateOf(false) }

    LaunchedEffect(client) {
        val starred = client.getStarredSongs()
        likedSongs = starred
        player.updateStarredIds(starred.map { it.id }.toSet())
    }

    fun navigate(target: WatchRoute) {
        previousRoute = route
        route = target
    }

    BackHandler(enabled = route != WatchRoute.HOME) {
        route = when (route) {
            WatchRoute.SONG_LIST -> previousRoute
            else -> WatchRoute.HOME
        }
    }

    when (route) {
        WatchRoute.HOME -> WatchHomeScreen(
            state = state,
            onOpenNowPlaying = { navigate(WatchRoute.NOW_PLAYING) },
            onOpenOffline = { navigate(WatchRoute.OFFLINE) },
            onOpenLiked = {
                navigate(WatchRoute.LIKED)
                scope.launch {
                    loadingList = true
                    val list = client.getStarredSongs()
                    likedSongs = list
                    player.updateStarredIds(list.map { it.id }.toSet())
                    loadingList = false
                }
            },
            onOpenPlaylists = {
                navigate(WatchRoute.PLAYLISTS)
                scope.launch {
                    loadingList = true
                    playlists = client.getPlaylists()
                    loadingList = false
                }
            },
            onPlayQuickMix = {
                scope.launch {
                    loadingList = true
                    val mix = client.getRandomSongs(30)
                    loadingList = false
                    if (mix.isNotEmpty()) {
                        player.playQueue(client, mix, 0)
                        navigate(WatchRoute.NOW_PLAYING)
                    }
                }
            },
            onOpenAlbums = {
                navigate(WatchRoute.ALBUMS)
                scope.launch {
                    loadingList = true
                    albums = client.getNewestAlbums(25)
                    loadingList = false
                }
            },
            onOpenSearch = {
                autoStartVoiceSearch = false
                navigate(WatchRoute.SEARCH)
            },
            onOpenVoiceSearch = {
                autoStartVoiceSearch = true
                navigate(WatchRoute.SEARCH)
            },
            onOpenSettings = { navigate(WatchRoute.SETTINGS) }
        )

        WatchRoute.NOW_PLAYING -> WatchNowPlayingScreen(
            client = client,
            state = state,
            player = player,
            onBack = { route = WatchRoute.HOME }
        )

        WatchRoute.OFFLINE -> WatchSongListScreen(
            title = "Đã tải (${state.downloadedSongs.size})",
            songs = state.downloadedSongs,
            loading = false,
            state = state,
            isOfflineScreen = true,
            onBack = { route = WatchRoute.HOME },
            onPlayAt = { idx ->
                player.playQueue(client, state.downloadedSongs, idx)
                navigate(WatchRoute.NOW_PLAYING)
            },
            onDownloadAll = null,
            onRemoveOffline = { sid -> player.removeDownloaded(sid) }
        )

        WatchRoute.LIKED -> WatchSongListScreen(
            title = "Bài đã thích",
            songs = likedSongs,
            loading = loadingList,
            state = state,
            isOfflineScreen = false,
            onBack = { route = WatchRoute.HOME },
            onPlayAt = { idx ->
                player.playQueue(client, likedSongs, idx)
                navigate(WatchRoute.NOW_PLAYING)
            },
            onDownloadAll = { player.downloadAll(client, likedSongs) },
            onRemoveOffline = null
        )

        WatchRoute.PLAYLISTS -> WatchPlaylistsScreen(
            playlists = playlists,
            loading = loadingList,
            onBack = { route = WatchRoute.HOME },
            onSelect = { pl ->
                activeListTitle = pl.name
                activeListSongs = emptyList()
                previousRoute = WatchRoute.PLAYLISTS
                route = WatchRoute.SONG_LIST
                scope.launch {
                    loadingList = true
                    activeListSongs = client.getPlaylistSongs(pl.id)
                    loadingList = false
                }
            }
        )

        WatchRoute.ALBUMS -> WatchAlbumsScreen(
            albums = albums,
            loading = loadingList,
            onBack = { route = WatchRoute.HOME },
            onSelect = { al ->
                activeListTitle = al.name
                activeListSongs = emptyList()
                previousRoute = WatchRoute.ALBUMS
                route = WatchRoute.SONG_LIST
                scope.launch {
                    loadingList = true
                    activeListSongs = client.getAlbumSongs(al.id)
                    loadingList = false
                }
            }
        )

        WatchRoute.SONG_LIST -> WatchSongListScreen(
            title = activeListTitle,
            songs = activeListSongs,
            loading = loadingList,
            state = state,
            isOfflineScreen = false,
            onBack = { route = previousRoute },
            onPlayAt = { idx ->
                player.playQueue(client, activeListSongs, idx)
                navigate(WatchRoute.NOW_PLAYING)
            },
            onDownloadAll = { player.downloadAll(client, activeListSongs) },
            onRemoveOffline = null
        )

        WatchRoute.SEARCH -> WatchSearchScreen(
            client = client,
            autoStartVoice = autoStartVoiceSearch,
            onAutoVoiceConsumed = { autoStartVoiceSearch = false },
            onBack = { route = WatchRoute.HOME },
            onPlayAt = { list, idx ->
                player.playQueue(client, list, idx)
                navigate(WatchRoute.NOW_PLAYING)
            }
        )

        WatchRoute.SETTINGS -> WatchSettingsScreen(
            client = client,
            state = state,
            player = player,
            onBack = { route = WatchRoute.HOME },
            onLogout = onLogout
        )
    }
}

@Composable
private fun WatchHomeScreen(
    state: WatchPlaybackState,
    onOpenNowPlaying: () -> Unit,
    onOpenOffline: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylists: () -> Unit,
    onPlayQuickMix: () -> Unit,
    onOpenAlbums: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenVoiceSearch: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta ->
            listState.dispatchRawDelta(delta * 52f)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                "KhoaFy",
                color = WatchAccent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }

        val cur = state.currentSong
        if (cur != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(WatchAccent.copy(alpha = 0.22f))
                        .border(1.dp, WatchAccent.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                        .clickable(onClick = onOpenNowPlaying)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = WatchAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            cur.title,
                            color = WatchText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            cur.artist,
                            color = WatchSubText,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(WatchCardAlt)
                    .border(1.dp, WatchAccent.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                    .clickable(onClick = onOpenSearch)
                    .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Tìm kiếm",
                    color = WatchText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onOpenVoiceSearch,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(WatchAccent)
                ) {
                    Icon(
                        Icons.Rounded.Mic,
                        contentDescription = "Voice Search",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        item { WatchMenuPill(Icons.Rounded.OfflinePin, "Đã tải (${state.downloadedSongs.size})", onOpenOffline) }
        item { WatchMenuPill(Icons.Rounded.Favorite, "Bài đã thích", onOpenLiked) }
        item { WatchMenuPill(Icons.Rounded.QueueMusic, "Playlist", onOpenPlaylists) }
        item { WatchMenuPill(Icons.Rounded.Shuffle, "Phát ngẫu nhiên", onPlayQuickMix) }
        item { WatchMenuPill(Icons.Rounded.Album, "Album mới", onOpenAlbums) }
        item { WatchMenuPill(Icons.Rounded.Settings, "Cài đặt", onOpenSettings) }
    }
}

@Composable
private fun WatchMenuPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(WatchCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            color = WatchText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WatchNowPlayingScreen(
    client: WatchSubsonicClient,
    state: WatchPlaybackState,
    player: WatchPlayerHolder,
    onBack: () -> Unit
) {
    val song = state.currentSong
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta ->
            player.adjustVolume(stepUp = delta < 0f)
        }
    }

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchBlack),
        contentAlignment = Alignment.Center
    ) {
        val artUrl = remember(song?.coverArtId) { client.getCoverArtUrl(song?.coverArtId, 300) }
        if (!artUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context).data(artUrl).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.90f))
                        )
                    )
            )
        }

        Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                style = stroke
            )
            drawArc(
                color = WatchAccent,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                style = stroke
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Back", tint = WatchSubText, modifier = Modifier.size(22.dp))
                }
                Text(
                    text = song?.title ?: "Chưa phát nhạc",
                    color = WatchText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee()
                )
                Text(
                    text = song?.artist ?: "",
                    color = WatchSubText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (song != null) {
                    Spacer(Modifier.height(3.dp))
                    WatchAudioQualityBadge(
                        song = song,
                        maxBitRateKbps = state.settings.maxBitRateKbps
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = { player.previous() },
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", tint = WatchText, modifier = Modifier.size(24.dp))
                }
                IconButton(
                    onClick = { player.togglePlayPause() },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(WatchAccent)
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = Color.Black,
                        modifier = Modifier.size(32.dp)
                    )
                }
                IconButton(
                    onClick = { player.next() },
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = WatchText, modifier = Modifier.size(24.dp))
                }
            }

            val isStarred = song != null && song.id in state.starredIds
            val isDownloaded = song != null && state.downloadedSongs.any { it.id == song.id }
            val isDownloading = song != null && song.id in state.downloadingIds

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { if (song != null) player.toggleStar(client, song) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (isStarred) WatchAccent else WatchSubText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = { player.adjustVolume(stepUp = false) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.VolumeDown, contentDescription = "Vol-", tint = WatchSubText, modifier = Modifier.size(19.dp))
                }
                IconButton(
                    onClick = { player.adjustVolume(stepUp = true) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Vol+", tint = WatchSubText, modifier = Modifier.size(19.dp))
                }
                IconButton(
                    onClick = { if (song != null && !isDownloaded) player.downloadSong(client, song) },
                    modifier = Modifier.size(34.dp)
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(color = WatchAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            if (isDownloaded) Icons.Rounded.OfflinePin else Icons.Rounded.Download,
                            contentDescription = "Download",
                            tint = if (isDownloaded) WatchAccent else WatchSubText,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchPlaylistsScreen(
    playlists: List<WatchPlaylist>,
    loading: Boolean,
    onBack: () -> Unit,
    onSelect: (WatchPlaylist) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta -> listState.dispatchRawDelta(delta * 52f) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { WatchHeaderRow("Playlist", onBack) }
        if (loading) {
            item { CircularProgressIndicator(color = WatchAccent, modifier = Modifier.padding(16.dp).size(24.dp)) }
        } else if (playlists.isEmpty()) {
            item { Text("Chưa có playlist", color = WatchSubText, fontSize = 12.sp) }
        } else {
            items(playlists, key = { it.id }) { pl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(WatchCard)
                        .clickable { onSelect(pl) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pl.name, color = WatchText, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pl.songCount} bài", color = WatchSubText, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchAlbumsScreen(
    albums: List<WatchAlbum>,
    loading: Boolean,
    onBack: () -> Unit,
    onSelect: (WatchAlbum) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta -> listState.dispatchRawDelta(delta * 52f) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { WatchHeaderRow("Album mới", onBack) }
        if (loading) {
            item { CircularProgressIndicator(color = WatchAccent, modifier = Modifier.padding(16.dp).size(24.dp)) }
        } else if (albums.isEmpty()) {
            item { Text("Chưa có album", color = WatchSubText, fontSize = 12.sp) }
        } else {
            items(albums, key = { it.id }) { al ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(WatchCard)
                        .clickable { onSelect(al) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Album, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(al.name, color = WatchText, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (al.artist.isNotBlank()) {
                            Text(al.artist, color = WatchSubText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchSongListScreen(
    title: String,
    songs: List<WatchSong>,
    loading: Boolean,
    state: WatchPlaybackState,
    isOfflineScreen: Boolean,
    onBack: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onDownloadAll: (() -> Unit)?,
    onRemoveOffline: ((String) -> Unit)?
) {
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta -> listState.dispatchRawDelta(delta * 52f) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        item { WatchHeaderRow(title, onBack) }

        if (!loading && songs.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onPlayAt(0) },
                        colors = ButtonDefaults.buttonColors(containerColor = WatchAccent),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Phát", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    if (onDownloadAll != null) {
                        Button(
                            onClick = onDownloadAll,
                            colors = ButtonDefaults.buttonColors(containerColor = WatchCardAlt),
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tải", color = WatchText, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (loading) {
            item { CircularProgressIndicator(color = WatchAccent, modifier = Modifier.padding(16.dp).size(24.dp)) }
        } else if (songs.isEmpty()) {
            item { Text(if (isOfflineScreen) "Chưa tải bài nào" else "Danh sách trống", color = WatchSubText, fontSize = 12.sp) }
        } else {
            itemsIndexed(songs, key = { idx, s -> "${s.id}_$idx" }) { idx, song ->
                val isCur = state.currentSong?.id == song.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isCur) WatchAccent.copy(alpha = 0.18f) else WatchCard)
                        .clickable { onPlayAt(idx) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            song.title,
                            color = if (isCur) WatchAccent else WatchText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            song.artist,
                            color = WatchSubText,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isOfflineScreen && onRemoveOffline != null) {
                        IconButton(
                            onClick = { onRemoveOffline(song.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(17.dp))
                        }
                    } else if (state.downloadedSongs.any { it.id == song.id }) {
                        Icon(Icons.Rounded.OfflinePin, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchSearchScreen(
    client: WatchSubsonicClient,
    autoStartVoice: Boolean = false,
    onAutoVoiceConsumed: () -> Unit = {},
    onBack: () -> Unit,
    onPlayAt: (List<WatchSong>, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WatchSong>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }

    fun doSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: query).trim()
        if (q.isBlank()) return
        voiceError = null
        scope.launch {
            searching = true
            results = client.searchSongs(q)
            searching = false
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                query = spoken
                doSearch(spoken)
            }
        }
    }

    fun launchVoiceSearch() {
        voiceError = null
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói tên bài hát hoặc ca sĩ...")
        }
        val launched = runCatching { voiceLauncher.launch(intent) }.isSuccess
        if (!launched) {
            voiceError = "Chưa có dịch vụ giọng nói (cài Google hoặc dùng mic trên Gboard)"
        }
    }

    LaunchedEffect(autoStartVoice) {
        if (autoStartVoice) {
            onAutoVoiceConsumed()
            launchVoiceSearch()
        }
    }

    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta -> listState.dispatchRawDelta(delta * 52f) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { WatchHeaderRow("Tìm kiếm", onBack) }
        item {
            Button(
                onClick = { launchVoiceSearch() },
                colors = ButtonDefaults.buttonColors(containerColor = WatchAccent),
                shape = RoundedCornerShape(22.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Voice Search", tint = Color.Black, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tìm bằng giọng nói", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
        if (voiceError != null) {
            item {
                Text(
                    voiceError!!,
                    color = Color(0xFFFFB4AB),
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Tên bài, ca sĩ...", fontSize = 11.sp) },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                trailingIcon = {
                    IconButton(onClick = { doSearch() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = WatchAccent, modifier = Modifier.size(18.dp))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (searching) {
            item { CircularProgressIndicator(color = WatchAccent, modifier = Modifier.size(22.dp)) }
        } else {
            itemsIndexed(results, key = { idx, s -> "${s.id}_$idx" }) { idx, song ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(WatchCard)
                        .clickable { onPlayAt(results, idx) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(song.title, color = WatchText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, color = WatchSubText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchSettingsScreen(
    client: WatchSubsonicClient,
    state: WatchPlaybackState,
    player: WatchPlayerHolder,
    onBack: () -> Unit,
    onLogout: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var cacheMb by remember { mutableStateOf(WatchCacheManager.getCacheSizeBytes(ctx) / (1024.0 * 1024.0)) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<WatchUpdateInfo?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadPct by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        WatchRotaryBus.events.collect { delta -> listState.dispatchRawDelta(delta * 52f) }
    }

    val bitrates = listOf(128 to "128k", 192 to "192k", 256 to "256k", 320 to "320k", 0 to "Gốc")
    val cacheLimits = listOf(128 to "128MB", 256 to "256MB", 512 to "512MB")

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { WatchHeaderRow("Cài đặt", onBack) }

        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(client.config.username, color = WatchAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    client.config.url.removePrefix("https://").removePrefix("http://"),
                    color = WatchSubText,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        item {
            Text("Chất lượng phát / tải", color = WatchSubText, fontSize = 11.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                bitrates.take(3).forEach { (br, lbl) ->
                    val sel = state.settings.maxBitRateKbps == br
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) WatchAccent else WatchCard)
                            .clickable { player.updateSettings(state.settings.copy(maxBitRateKbps = br)) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(lbl, color = if (sel) Color.Black else WatchText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bitrates.drop(3).forEach { (br, lbl) ->
                    val sel = state.settings.maxBitRateKbps == br
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) WatchAccent else WatchCard)
                            .clickable { player.updateSettings(state.settings.copy(maxBitRateKbps = br)) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(lbl, color = if (sel) Color.Black else WatchText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Text("Cache: ${String.format("%.1f", cacheMb)} / ${state.settings.cacheMaxMb} MB", color = WatchSubText, fontSize = 11.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cacheLimits.forEach { (mb, lbl) ->
                    val sel = state.settings.cacheMaxMb == mb
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) WatchAccent else WatchCard)
                            .clickable { player.updateSettings(state.settings.copy(cacheMaxMb = mb)) }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text(lbl, color = if (sel) Color.Black else WatchText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    player.clearCache()
                    cacheMb = WatchCacheManager.getCacheSizeBytes(ctx) / (1024.0 * 1024.0)
                },
                colors = ButtonDefaults.buttonColors(containerColor = WatchCardAlt),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Xóa cache & nhạc đã tải", color = WatchText, fontSize = 11.sp)
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(WatchCard)
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Cập nhật (GitHub)", color = WatchSubText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Button(
                    enabled = !checkingUpdate && !downloadingUpdate,
                    onClick = {
                        checkingUpdate = true
                        updateError = null
                        scope.launch {
                            val res = WatchUpdater.checkLatestRelease(ctx)
                            checkingUpdate = false
                            if (res.isSuccess) {
                                updateInfo = res.getOrNull()
                            } else {
                                updateError = res.exceptionOrNull()?.message ?: "Không kiểm tra được"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WatchCardAlt),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (checkingUpdate) {
                        CircularProgressIndicator(color = WatchAccent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Đang kiểm tra...", color = WatchText, fontSize = 11.sp)
                    } else {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = WatchAccent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kiểm tra cập nhật", color = WatchText, fontSize = 11.sp)
                    }
                }

                val info = updateInfo
                if (info != null) {
                    if (info.hasUpdate) {
                        Text(
                            "Có bản mới v${info.latestVersion}",
                            color = WatchAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (downloadingUpdate) {
                            LinearProgressIndicator(
                                progress = { downloadPct / 100f },
                                color = WatchAccent,
                                trackColor = WatchCardAlt,
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                            Text("Đang tải... $downloadPct%", color = WatchSubText, fontSize = 10.sp)
                        } else if (!info.apkDownloadUrl.isNullOrBlank()) {
                            Button(
                                onClick = {
                                    downloadingUpdate = true
                                    downloadPct = 0
                                    updateError = null
                                    scope.launch {
                                        val dlRes = WatchUpdater.downloadAndInstallApk(
                                            context = ctx,
                                            apkUrl = info.apkDownloadUrl,
                                            onProgress = { pct -> downloadPct = pct }
                                        )
                                        downloadingUpdate = false
                                        if (dlRes.isFailure) {
                                            updateError = dlRes.exceptionOrNull()?.message
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = WatchAccent),
                                shape = RoundedCornerShape(18.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.Black, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Tải & Cài đặt", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    } else {
                        Text(
                            "Đã mới nhất (v${info.currentVersion})",
                            color = Color(0xFF4ADE80),
                            fontSize = 10.sp
                        )
                    }
                }

                if (!updateError.isNullOrBlank()) {
                    Text(
                        updateError!!,
                        color = Color(0xFFFFB4AB),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item {
            Button(
                onClick = onLogout,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A1C1C)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Đăng xuất", color = Color(0xFFFFB4AB), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        item {
            Text("KhoaFy Watch v1.0.3", color = WatchSubText.copy(alpha = 0.6f), fontSize = 10.sp)
        }
    }
}


@Composable
private fun WatchAudioQualityBadge(
    song: WatchSong,
    maxBitRateKbps: Int
) {
    val suffixUp = song.suffix.trim().uppercase()
    val isLosslessSource = suffixUp in setOf("FLAC", "ALAC", "WAV", "AIFF", "APE", "DSF", "DFF") ||
        song.bitRate >= 700

    val (label, accentColor) = when {
        maxBitRateKbps == 0 && isLosslessSource -> {
            val fmt = suffixUp.ifBlank { "FLAC" }
            val text = if (song.bitRate > 0) "$fmt • ${song.bitRate} kbps" else "$fmt • Lossless"
            text to Color(0xFFFFD54F) // Gold Hi-Res / Lossless badge
        }
        maxBitRateKbps == 0 -> {
            val fmt = suffixUp.ifBlank { "AUDIO" }
            val text = if (song.bitRate > 0) "$fmt • ${song.bitRate} kbps" else fmt
            text to WatchAccent
        }
        isLosslessSource -> {
            val fmt = suffixUp.ifBlank { "FLAC" }
            "$fmt → $maxBitRateKbps kbps" to WatchAccent
        }
        song.bitRate in 1..maxBitRateKbps -> {
            val fmt = suffixUp.ifBlank { "AUDIO" }
            "$fmt • ${song.bitRate} kbps" to (if (song.bitRate >= 256) WatchAccent else WatchSubText)
        }
        else -> {
            val fmt = suffixUp.ifBlank { "AUDIO" }
            "$fmt • $maxBitRateKbps kbps" to (if (maxBitRateKbps >= 256) WatchAccent else WatchSubText)
        }
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accentColor.copy(alpha = 0.16f))
            .border(0.8.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = label,
            color = accentColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WatchHeaderRow(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = WatchAccent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            color = WatchAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
