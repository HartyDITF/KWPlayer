package fyi.kiyori.modernmediaplayer

import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import java.util.Locale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import fyi.kiyori.modernmediaplayer.data.settings.KwSettingsRepository
import fyi.kiyori.modernmediaplayer.feature.library.FolderBrowser
import fyi.kiyori.modernmediaplayer.feature.nowplaying.NowPlayingScreen
import fyi.kiyori.modernmediaplayer.feature.video.VideoLibraryTab
import fyi.kiyori.modernmediaplayer.feature.video.VideoPlayerScreen
import fyi.kiyori.modernmediaplayer.feature.video.VideoTabColors
import fyi.kiyori.modernmediaplayer.feature.themes.ThemesDialog
import fyi.kiyori.modernmediaplayer.core.design.theme.KwTheme
import fyi.kiyori.modernmediaplayer.core.design.theme.kwSkin

private data class PlayerColors(
    val background: Color, val surface: Color, val raised: Color,
    val accent: Color, val text: Color, val muted: Color
)

private val tabs = listOf("Видео", "Аудио", "Обзор", "Плейлист", "Ещё")
private val tabIcons = mapOf("Видео" to "▣", "Аудио" to "♫", "Обзор" to "▤", "Плейлист" to "≡", "Ещё" to "•••")

@androidx.compose.runtime.Composable
private fun tabStringResource(tab: String): Int = when (tab) {
    "Видео" -> R.string.tab_video
    "Аудио" -> R.string.tab_audio
    "Обзор" -> R.string.tab_browse
    "Плейлист" -> R.string.tab_playlist
    "Ещё" -> R.string.tab_more
    else -> R.string.tab_video
}

private fun colorsForSkin(skin: String): PlayerColors {
    val tokens = kwSkin(skin)
    return PlayerColors(
        background = tokens.bg,
        surface = tokens.surface,
        raised = tokens.raised,
        accent = tokens.accent,
        text = tokens.text,
        muted = tokens.muted
    )
}

private fun skinShape(skin: String) = RoundedCornerShape(kwSkin(skin).cornerCard)

private fun topTabs(skin: String) = kwSkin(skin).navOnTop

class MainActivity : ComponentActivity() {
    private val controllerState = mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            val controller by controllerState
            KwPlayerScreen(controller)
        }
    }

    override fun onStart() {
        super.onStart()
        if (controllerFuture == null) {
            val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
            controllerFuture = MediaController.Builder(this, token).buildAsync().also { future ->
                future.addListener({
                    try { controllerState.value = future.get() }
                    catch (_: Exception) { controllerState.value = null }
                }, MoreExecutors.directExecutor())
            }
        }
    }

    override fun onDestroy() {
        controllerState.value = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun KwPlayerScreen(controller: MediaController?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("kw_player_settings", android.content.Context.MODE_PRIVATE) }
    var skin by remember { mutableStateOf(prefs.getString("skin", "standard") ?: "standard") }
    var tab by remember { mutableStateOf("Видео") }
    val tabScrollPositions = remember { mutableStateMapOf<String, Int>() }
    var media by remember { mutableStateOf(MediaLibrary.loadItems(context)) }
    var folders by remember { mutableStateOf(MediaLibrary.folders(context)) }
    var query by remember { mutableStateOf("") }
    var sortNewest by remember { mutableStateOf(false) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var recentOnly by remember { mutableStateOf(false) }
    var unwatchedOnly by remember { mutableStateOf(false) }
    var unwatchedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var videoProgress by remember { mutableStateOf<Map<String, Pair<Long, Long>>>(emptyMap()) }
    var selectedFolderUri by remember { mutableStateOf<String?>(null) }
    var videoLayout by remember { mutableStateOf(0) } // 0: feed, 1: list, 2: grid
    var scanBusy by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf("Включите «Все видео и вся музыка» или добавьте папку.") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    val update by UpdateManager.state.collectAsState()
    var autoUpdateEnabled by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var showSkins by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(false) }
    var activePlayerScreen by remember { mutableStateOf("library") }
    var isVideoItem by remember { mutableStateOf(false) }
    var accentColor by remember { mutableStateOf(Color(0xFFFF8F1F)) }
    val settingsRepository = remember { KwSettingsRepository(context) }
    val settingsScope = rememberCoroutineScope()
    var backgroundPlaybackEnabled by remember { mutableStateOf(false) }

    val colors = colorsForSkin(skin).copy(accent = accentColor)
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = skin == "light"
                isAppearanceLightNavigationBars = skin == "light"
            }
        }
    }
    val shape = skinShape(skin)
    val favorites = MediaLibrary.favorites(context)
    val history = MediaLibrary.history(context)

    LaunchedEffect(settingsRepository) {
        settingsRepository.settings.collect { settings ->
            skin = settings.skin
            val storedAccent = Color(settings.accentArgb)
            if (storedAccent.alpha > 0f) {
                accentColor = storedAccent
            } else {
                // Repair transparent ARGB values saved by the previous packed-Color conversion.
                val fallbackAccent = kwSkin(settings.skin).accent
                accentColor = fallbackAccent
                settingsScope.launch { settingsRepository.setAccent(fallbackAccent.toArgb()) }
            }
            backgroundPlaybackEnabled = settings.backgroundPlaybackEnabled
            autoUpdateEnabled = settings.autoUpdateEnabled
            videoLayout = settings.videoLayout
        }
    }
    LaunchedEffect(Unit) {
        if (!UpdateManager.checkedThisProcess) {
            UpdateManager.checkedThisProcess = true
            val auto = runCatching { settingsRepository.settings.first().autoUpdateEnabled }.getOrDefault(false)
            UpdateManager.check(context.applicationContext, auto)
        }
    }
    LaunchedEffect(context) {
        val stored = withContext(Dispatchers.IO) { MediaLibrary.loadFromRoom(context) }
        if (stored.isNotEmpty()) media = stored
        else withContext(Dispatchers.IO) { MediaLibrary.saveToRoom(context, media) }
        // The library is refreshed on every launch, so new and deleted files show up by themselves.
        if (MediaLibrary.folders(context).isNotEmpty() || (MediaLibrary.deviceScanEnabled(context) && MediaLibrary.hasDeviceAccess(context))) {
            scanBusy = true
            scanMessage = "Обновляем медиатеку…"
            val fresh = withContext(Dispatchers.IO) { MediaLibrary.scan(context) }
            media = fresh
            scanBusy = false
            scanMessage = "Найдено файлов: ${fresh.size}"
        }
    }

    LaunchedEffect(context, controller, activePlayerScreen, isPlaying) {
        if (activePlayerScreen == "library" && !isPlaying) {
            unwatchedUris = withContext(Dispatchers.IO) {
                runCatching { fyi.kiyori.modernmediaplayer.data.database.KwDatabase.get(context).mediaDao().getUnwatchedUris().toSet() }
                    .getOrDefault(emptySet())
            }
            videoProgress = withContext(Dispatchers.IO) {
                runCatching {
                    fyi.kiyori.modernmediaplayer.data.database.KwDatabase.get(context).mediaDao().getProgress()
                        .associate { it.uri to (it.lastPositionMs to it.durationMs) }
                }.getOrDefault(emptyMap())
            }
        }
    }

    var deviceScan by remember { mutableStateOf(MediaLibrary.deviceScanEnabled(context)) }
    fun startScan(message: String = "Идёт поиск аудио и видео…") {
        if (scanBusy) return
        scanBusy = true
        scanMessage = message
        Thread {
            val result = MediaLibrary.scan(context)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                media = result
                scanBusy = false
                scanMessage = "Найдено файлов: ${result.size}"
            }
        }.start()
    }
    val devicePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (MediaLibrary.hasDeviceAccess(context)) {
            MediaLibrary.setDeviceScanEnabled(context, true)
            deviceScan = true
            startScan("Ищем всё видео и музыку на телефоне…")
        } else {
            deviceScan = false
            scanMessage = "Без доступа к медиафайлам нельзя просканировать весь телефон. Разрешите его в настройках Android."
        }
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) {}
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "Медиафайл"
            isVideoItem = context.contentResolver.getType(uri)?.startsWith("video/") == true
            activePlayerScreen = if (isVideoItem) "video" else "audio"
            playItem(uri, name, controller) { selectedUri = it; selectedName = name; playbackError = null }
            MediaLibrary.addHistory(context, uri.toString())
        }
    }
    val openFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try { context.contentResolver.takePersistableUriPermission(uri, flags) }
            catch (_: SecurityException) {
                try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: SecurityException) {}
            }
            MediaLibrary.addFolder(context, uri)
            folders = MediaLibrary.folders(context)
            scanMessage = "Папка добавлена. Нажми «Сканировать»."
        }
    }

    LaunchedEffect(selectedUri, controller) {
        val uri = selectedUri ?: return@LaunchedEffect
        val player = controller ?: return@LaunchedEffect
        // Do not replace a queue already created by startLibraryItem.
        if (player.currentMediaItem?.localConfiguration?.uri != uri) {
            val item = MediaItem.Builder().setUri(uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(selectedName ?: "KW Player").setArtist("KW Player").build())
                .build()
            player.setMediaItem(item)
            player.prepare()
            player.play()
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "Не удалось воспроизвести файл. Проверь формат и доступ к нему."
            }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }

    DisposableEffect(context, controller, activePlayerScreen, backgroundPlaybackEnabled) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                activePlayerScreen == "video" &&
                !backgroundPlaybackEnabled
            ) {
                controller?.pause()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    if (showSkins) {
        ThemesDialog(
            selected = skin,
            selectedAccent = accentColor,
            onSelect = { key ->
                skin = key
                accentColor = kwSkin(key).accent
                settingsScope.launch {
                    settingsRepository.setSkin(key)
                    settingsRepository.setAccent(kwSkin(key).accent.toArgb())
                }
            },
            onAccent = { color -> accentColor = color; settingsScope.launch { settingsRepository.setAccent(color.toArgb()) } },
            onDismiss = { showSkins = false }
        )
    }

    KwTheme(accent = colors.accent, light = skin == "light" || skin == "classic_vlc", skinId = skin) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (tab == "Настройки") stringResource(R.string.settings_title) else if (skin == "retro" || skin == "winamp") "KW PLAYER / ${tab.uppercase(Locale.ROOT)}" else stringResource(R.string.app_name),
                            color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(if (tab == "Настройки") stringResource(R.string.settings_subtitle) else if (skin == "winamp") stringResource(R.string.winamp_subtitle) else stringResource(R.string.local_player_subtitle),
                        color = colors.muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                    }
                    update.release?.let { release ->
                        Text(
                            when {
                                update.apk != null -> "Установить"
                                update.downloading -> "${((update.progress?.fraction ?: 0f) * 100).toInt()}%"
                                else -> "Обновление ${release.versionName}"
                            },
                            color = colors.background, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(colors.accent)
                                .clickable { tab = "Настройки" }.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    TextButton(onClick = { searchExpanded = !searchExpanded }) {
                        Text(stringResource(R.string.search), color = colors.accent, fontSize = 14.sp)
                    }
                    TextButton(onClick = { tab = if (tab == "Настройки") "Видео" else "Настройки" }) {
                        Text(if (tab == "Настройки") stringResource(R.string.back) else "⚙", color = colors.accent, fontSize = 22.sp)
                    }
                }

                if (searchExpanded && tab != "Видео") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        label = { Text(stringResource(R.string.search_library)) },
                        singleLine = true
                    )
                }

                if (topTabs(skin)) {
                    Row(Modifier.fillMaxWidth().background(colors.surface), horizontalArrangement = Arrangement.SpaceEvenly) {
                        tabs.forEach { name ->
                            TextButton(
                                onClick = { tab = name },
                                modifier = Modifier.weight(1f).background(
                                    if (tab == name) colors.raised else Color.Transparent,
                                    skinShape(skin)
                                )
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(tabIcons[name] ?: "", color = if (tab == name) colors.accent else colors.muted)
                                    Text(stringResource(tabStringResource(name)).uppercase(Locale.ROOT), color = if (tab == name) colors.text else colors.muted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }

                key(tab) {
                    val tabScrollState = rememberScrollState(tabScrollPositions[tab] ?: 0)
                    DisposableEffect(tab, tabScrollState) {
                        onDispose { tabScrollPositions[tab] = tabScrollState.value }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            .then(if (tab == "Видео" || tab == "Аудио") Modifier else Modifier.verticalScroll(tabScrollState))
                            .then(
                                if (tab == "Видео" || tab == "Аудио") Modifier
                                else Modifier.padding(horizontal = if (skin == "amoled") 0.dp else 16.dp, vertical = 12.dp)
                            ),
                        verticalArrangement = if (tab == "Видео" || tab == "Аудио") Arrangement.Top else Arrangement.spacedBy(12.dp)
                    ) {
                    when (tab) {
                        "Видео" -> {
                            val shownVideos = remember(
                                media, query, sortNewest, favoritesOnly, favorites, recentOnly,
                                history, selectedFolderUri, unwatchedOnly, unwatchedUris
                            ) {
                                filterMedia(
                                    media.filter { it.isVideo }, query, sortNewest, favoritesOnly, favorites,
                                    recentOnly, history.toSet(), selectedFolderUri, unwatchedOnly, unwatchedUris
                                )
                            }
                            VideoLibraryTab(
                                items = shownVideos,
                                totalVideos = media.count { it.isVideo },
                                folders = folders.sorted(),
                                favorites = favorites,
                                progress = videoProgress,
                                layout = videoLayout,
                                onLayout = { mode ->
                                    videoLayout = mode
                                    settingsScope.launch { settingsRepository.setVideoLayout(mode) }
                                },
                                query = query,
                                onQuery = { query = it },
                                quick = when {
                                    recentOnly -> 1
                                    favoritesOnly -> 2
                                    unwatchedOnly -> 3
                                    else -> 0
                                },
                                onQuick = { value ->
                                    recentOnly = value == 1
                                    favoritesOnly = value == 2
                                    unwatchedOnly = value == 3
                                },
                                sortNewest = sortNewest,
                                onSortNewest = { sortNewest = it },
                                selectedFolder = selectedFolderUri,
                                onFolder = { selectedFolderUri = it },
                                colors = VideoTabColors(colors.background, colors.surface, colors.raised, colors.accent, colors.text, colors.muted),
                                onPlay = { item -> startLibraryItem(item, controller, { selectedUri = it.uri; selectedName = MediaTitles.title(it); isVideoItem = it.isVideo; activePlayerScreen = if (it.isVideo) "video" else "audio"; playbackError = null }, context) },
                                onPlayQueue = { item, queue -> startLibraryItem(item, controller, { selectedUri = it.uri; selectedName = MediaTitles.title(it); isVideoItem = true; activePlayerScreen = "video"; playbackError = null }, context, queue) },
                                onPlayAll = { list, shuffle -> list.firstOrNull()?.let { first -> startLibraryItem((if (shuffle) list.random() else first), controller, { selectedUri = it.uri; selectedName = MediaTitles.title(it); isVideoItem = true; activePlayerScreen = "video"; playbackError = null }, context, list, shuffle) } },
                                onFavorite = { item -> MediaLibrary.toggleFavorite(context, item.uri.toString()); media = media.toList() },
                                onOpenFile = { openFile.launch(arrayOf("video/*")) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        "Аудио" -> {
                            var audioFolders by rememberSaveable { mutableStateOf(false) }
                            val shownAudio = remember(media, query, sortNewest, favoritesOnly, favorites, recentOnly, history, selectedFolderUri) {
                                filterMedia(media.filter { it.isAudio }, query, sortNewest, favoritesOnly, favorites, recentOnly, history.toSet(), selectedFolderUri)
                            }
                            val playAudio: (LocalMediaItem, List<LocalMediaItem>?, Boolean) -> Unit = { item, queue, shuffle ->
                                startLibraryItem(item, controller, { selectedUri = it.uri; selectedName = MediaTitles.title(it); isVideoItem = false; activePlayerScreen = "audio"; playbackError = null }, context, queue, shuffle)
                            }
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                PageTitle("Аудио", "Музыкальная библиотека", colors)
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Все треки", color = if (!audioFolders) colors.background else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.background(if (!audioFolders) colors.accent else colors.raised, RoundedCornerShape(50)).clickable { audioFolders = false }.padding(horizontal = 14.dp, vertical = 7.dp))
                                    Text("Папки", color = if (audioFolders) colors.background else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.background(if (audioFolders) colors.accent else colors.raised, RoundedCornerShape(50)).clickable { audioFolders = true }.padding(horizontal = 14.dp, vertical = 7.dp))
                                }
                            }
                            if (audioFolders) {
                                FolderBrowser(
                                    items = shownAudio, video = false,
                                    colors = VideoTabColors(colors.background, colors.surface, colors.raised, colors.accent, colors.text, colors.muted),
                                    onPlay = { item, queue -> playAudio(item, queue, false) },
                                    onPlayAll = { list, shuffle -> list.firstOrNull()?.let { playAudio(if (shuffle) list.random() else it, list, shuffle) } },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    LibraryControls(query, { query = it }, sortNewest, { sortNewest = it }, favoritesOnly, { favoritesOnly = it; recentOnly = false; unwatchedOnly = false }, recentOnly, { recentOnly = it; favoritesOnly = false; unwatchedOnly = false }, unwatchedOnly, { unwatchedOnly = it; favoritesOnly = false; recentOnly = false }, folders, selectedFolderUri, { selectedFolderUri = it }, colors, showUnwatched = false)
                                    MediaList(
                                        items = shownAudio,
                                        favorites = favorites, colors = colors, skin = skin,
                                        onPlay = { item -> playAudio(item, null, false) },
                                        onFavorite = { item -> MediaLibrary.toggleFavorite(context, item.uri.toString()); media = media.toList() }
                                    )
                                    TextButton(onClick = { openFile.launch(arrayOf("audio/*")) }) { Text("Открыть аудиофайл", color = colors.accent) }
                                }
                            }
                        }
                        "Обзор" -> {
                            PageTitle("Обзор", "Папки, история и избранное", colors)
                            Panel(skin, colors) {
                                Text("ВСЁ НА ТЕЛЕФОНЕ", color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Все видео и вся музыка", color = colors.text, fontSize = 14.sp)
                                        Text(
                                            "Одним действием: без выбора папок. Список обновляется при каждом запуске приложения.",
                                            color = colors.muted, fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = deviceScan,
                                        onCheckedChange = { enabled ->
                                            if (!enabled) {
                                                MediaLibrary.setDeviceScanEnabled(context, false)
                                                deviceScan = false
                                                startScan()
                                            } else if (MediaLibrary.hasDeviceAccess(context)) {
                                                MediaLibrary.setDeviceScanEnabled(context, true)
                                                deviceScan = true
                                                startScan("Ищем всё видео и музыку на телефоне…")
                                            } else {
                                                devicePermission.launch(MediaLibrary.devicePermissions())
                                            }
                                        }
                                    )
                                }
                            }
                            Panel(skin, colors) {
                                Text("ПАПКИ", color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text("Либо выберите отдельные папки. Библиотека обновляется при каждом запуске и по кнопке.", color = colors.muted, fontSize = 12.sp)
                                ActionButton(colors, "Добавить папку") { openFolder.launch(null) }
                                ActionButton(colors, if (scanBusy) "Сканирование…" else "Сканировать медиатеку", enabled = !scanBusy) { startScan() }
                                Text(scanMessage, color = colors.muted, fontSize = 11.sp)
                                folders.forEach { folder ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(folder.substringAfterLast('/').take(38), color = colors.text, modifier = Modifier.weight(1f), fontSize = 11.sp)
                                        TextButton(onClick = {
                                            MediaLibrary.removeFolder(context, folder)
                                            folders = MediaLibrary.folders(context)
                                            if (selectedFolderUri == folder) selectedFolderUri = null
                                        }) { Text("Убрать", color = colors.muted) }
                                    }
                                }
                            }
                            Panel(skin, colors) {
                                Text("ИЗБРАННОЕ", color = colors.accent, fontWeight = FontWeight.Bold)
                                MediaList(
                                    media.filter { favorites.contains(it.uri.toString()) }, favorites, colors, skin,
                                    onPlay = { item -> startLibraryItem(item, controller, { selectedUri = it.uri; selectedName = MediaTitles.title(it); isVideoItem = it.isVideo; activePlayerScreen = if (it.isVideo) "video" else "audio"; playbackError = null }, context) },
                                    onFavorite = { item -> MediaLibrary.toggleFavorite(context, item.uri.toString()); media = media.toList() }
                                )
                            }
                            Panel(skin, colors) {
                                Text("НЕДАВНО ОТКРЫТЫЕ", color = colors.accent, fontWeight = FontWeight.Bold)
                                history.take(12).forEach { uri ->
                                    val item = media.firstOrNull { it.uri.toString() == uri }
                                    if (item != null) {
                                        TextButton(onClick = {
                                            startLibraryItem(item, controller, {
                                                selectedUri = it.uri
                                                selectedName = MediaTitles.title(it)
                                                isVideoItem = it.isVideo
                                                activePlayerScreen = if (it.isVideo) "video" else "audio"
                                                playbackError = null
                                            }, context)
                                        }) {
                                            Text(item.name, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                                if (history.isEmpty()) Text("История пока пуста.", color = colors.muted, fontSize = 12.sp)
                            }
                        }
                        "Плейлист" -> {
                            PageTitle("Плейлист", "Текущая очередь Media3", colors)
                            Panel(skin, colors) {
                                if (controller != null && controller.mediaItemCount > 0) {
                                    repeat(controller.mediaItemCount) { index ->
                                        val title = controller.getMediaItemAt(index).mediaMetadata.title?.toString() ?: "Медиафайл ${index + 1}"
                                        TextButton(onClick = { controller.seekToDefaultPosition(index); controller.play() }) {
                                            Text("${index + 1}. $title", color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                } else {
                                    Text("Очередь пуста. Запусти файл из медиатеки.", color = colors.muted)
                                }
                            }
                        }
                        "Ещё" -> {
                            PageTitle("Ещё", "Дополнительные возможности KW Player", colors)
                            Panel(skin, colors) {
                                Text("НАСТРОЙКИ", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text("Оформление и обновления находятся в настройках приложения. Скорость, фон и другие параметры воспроизведения — в самом видеоплеере.", color = colors.muted, fontSize = 12.sp)
                                ActionButton(colors, "Открыть настройки") { tab = "Настройки" }
                            }
                            Panel(skin, colors) {
                                Text("KW PLAYER", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text("Kibato Watch Player • ${BuildConfig.VERSION_NAME}", color = colors.text)
                                Text("Локальный медиаплеер без рекламы, аккаунтов и отправки медиаданных.", color = colors.muted, fontSize = 11.sp)
                            }
                        }
                        "Настройки" -> {
                            PageTitle("Настройки", "Внешний вид и обновления", colors)
                            Panel(skin, colors) {
                                Text("ВНЕШНИЙ ВИД", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text("Выбери оформление. Каждый скин меняет палитру, форму панелей и расположение навигации.", color = colors.muted, fontSize = 12.sp)
                                ActionButton(colors, "Настроить оформление") { showSkins = true }
                            }
                            Panel(skin, colors) {
                                Text("ОБНОВЛЕНИЯ", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Column {
                                    Text("KW Player ${BuildConfig.VERSION_NAME}", color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    Text(update.message, color = colors.muted, fontSize = 12.sp)
                                }
                                val release = update.release
                                if (release != null) {
                                    Column(
                                        Modifier.fillMaxWidth().background(colors.raised, RoundedCornerShape(12.dp)).padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            "Доступна версия ${release.versionName} · ${String.format(Locale.US, "%.1f", release.apkSize / 1_048_576f)} МБ",
                                            color = colors.accent, fontWeight = FontWeight.SemiBold
                                        )
                                        Text(release.notes.take(350), color = colors.muted, fontSize = 11.sp)
                                    }
                                }
                                val progress = update.progress
                                if (update.downloading || (progress != null && update.apk == null)) {
                                    val fraction = progress?.fraction ?: 0f
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                if (update.downloading) "Загрузка… ${(fraction * 100).toInt()}%" else "Загрузка приостановлена · ${(fraction * 100).toInt()}%",
                                                color = colors.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                                            )
                                            if (update.downloading && (progress?.bytesPerSecond ?: 0L) > 0L) {
                                                Text(String.format(Locale.US, "%.1f МБ/с", progress!!.bytesPerSecond / 1_048_576f), color = colors.muted, fontSize = 12.sp)
                                            }
                                        }
                                        androidx.compose.material3.LinearProgressIndicator(
                                            progress = { fraction },
                                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                            color = colors.accent,
                                            trackColor = colors.raised
                                        )
                                        if (progress != null && progress.total > 0L) {
                                            Text(
                                                String.format(Locale.US, "%.1f из %.1f МБ", progress.downloaded / 1_048_576f, progress.total / 1_048_576f),
                                                color = colors.muted, fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                                if (update.downloading) {
                                    ActionButton(colors, "Приостановить") { UpdateManager.pause() }
                                } else if (update.apk != null) {
                                    ActionButton(colors, "Установить обновление") {
                                        val activity = context as? Activity ?: return@ActionButton
                                        val launched = AppUpdater.install(activity, update.apk!!)
                                        UpdateManager.update { it.copy(message = if (launched) "Подтвердите установку в Android." else "Разрешите установку APK и нажмите ещё раз.") }
                                    }
                                } else if (release != null) {
                                    ActionButton(
                                        colors,
                                        if (progress != null && progress.downloaded > 0L) "Продолжить загрузку" else "Скачать обновление",
                                        enabled = !update.checking
                                    ) { UpdateManager.startDownload(context.applicationContext) }
                                }
                                if (!update.downloading) {
                                    TextButton(
                                        onClick = { UpdateManager.check(context.applicationContext, autoUpdateEnabled) },
                                        enabled = !update.checking
                                    ) { Text(if (update.checking) "Проверяем…" else "Проверить обновления", color = colors.accent) }
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Автообновление в фоне", color = colors.text, fontSize = 14.sp)
                                        Text(
                                            "Новая версия скачивается сама, прогресс виден в шторке уведомлений. Установку подтверждает Android. Проверка идёт при каждом запуске.",
                                            color = colors.muted, fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = autoUpdateEnabled,
                                        onCheckedChange = { enabled ->
                                            autoUpdateEnabled = enabled
                                            settingsScope.launch { settingsRepository.setAutoUpdateEnabled(enabled) }
                                            if (enabled) {
                                                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                                        context, android.Manifest.permission.POST_NOTIFICATIONS
                                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                                ) notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                if (update.release != null && update.apk == null && !update.downloading) {
                                                    UpdateManager.startDownload(context.applicationContext)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                            Panel(skin, colors) {
                                Text("KW Player — Kibato Watch Player", color = colors.text, fontWeight = FontWeight.SemiBold)
                                Text("Локальный плеер без рекламы, аккаунтов и отправки медиаданных.", color = colors.muted, fontSize = 11.sp)
                            }
                        }
                    }
                    playbackError?.let { Text(it, color = Color(0xFFFF8B8B), fontSize = 12.sp) }
                    Spacer(Modifier.height(8.dp))
                    }
                }

                if (selectedUri != null && activePlayerScreen == "library") {
                    MiniPlayback(
                        colors = colors,
                        title = selectedName,
                        playing = isPlaying,
                        onOpen = { activePlayerScreen = if (isVideoItem) "video" else "audio" },
                        onToggle = { if (isPlaying) controller?.pause() else controller?.play() },
                        onStop = {
                            controller?.stop()
                            controller?.clearMediaItems()
                            selectedUri = null
                            selectedName = null
                            playbackError = null
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        artworkUri = selectedUri,
                        isVideo = isVideoItem
                    )
                }

                if (!topTabs(skin)) {
                    NavigationBar(containerColor = colors.surface) {
                        tabs.forEach { name ->
                            NavigationBarItem(
                                selected = tab == name,
                                onClick = { tab = name; query = ""; favoritesOnly = false },
                                icon = { Text(tabIcons[name] ?: "", color = if (tab == name) colors.accent else colors.muted) },
                                label = { Text(stringResource(tabStringResource(name)), fontSize = 9.sp) }
                            )
                        }
                    }
                } else {
                    Text("KIBATO WATCH PLAYER • ${BuildConfig.VERSION_NAME}", color = colors.muted, fontSize = 9.sp,
                        modifier = Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding().padding(8.dp))
                }
            }
            if (activePlayerScreen == "audio") {
                Dialog(onDismissRequest = { activePlayerScreen = "library" }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = colors.background) {
                        NowPlayingScreen(controller, selectedName ?: "KW Player", colors.accent, colors.background, colors.surface) { activePlayerScreen = "library" }
                    }
                }
            } else if (activePlayerScreen == "video") {
                Dialog(onDismissRequest = { activePlayerScreen = "library" }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    VideoPlayerScreen(
                            controller = controller,
                            title = selectedName ?: "Видео",
                            accent = colors.accent,
                            backgroundPlaybackEnabled = backgroundPlaybackEnabled,
                            onBackgroundPlaybackChange = { enabled ->
                                backgroundPlaybackEnabled = enabled
                                settingsScope.launch { settingsRepository.setBackgroundPlaybackEnabled(enabled) }
                            },
                            onClose = {
                                if (!backgroundPlaybackEnabled) controller?.pause()
                                activePlayerScreen = "library"
                            }
                        )
                }
            }
        }
    }
}

private fun playItem(uri: Uri, name: String, controller: MediaController?, onSelected: (Uri) -> Unit) {
    onSelected(uri)
    controller?.let {
        it.setMediaItem(MediaItem.Builder().setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).setArtist("KW Player").build()).build())
        it.prepare()
        it.play()
    }
}

private fun startLibraryItem(
    item: LocalMediaItem,
    controller: MediaController?,
    onSelected: (LocalMediaItem) -> Unit,
    context: android.content.Context,
    queue: List<LocalMediaItem>? = null,
    shuffle: Boolean = false
) {
    onSelected(item)
    MediaLibrary.addHistory(context, item.uri.toString())
    val player = controller ?: return
    val appContext = context.applicationContext
    Thread {
        val source = (queue ?: MediaLibrary.loadItems(appContext)
            .filter { if (item.isAudio) it.isAudio else it.isVideo })
            .take(500)
        val safeQueue = if (source.any { it.uri == item.uri }) source else listOf(item)
        val startIndex = safeQueue.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        val current = if (item.isAudio) MediaTitles.withTags(appContext, item) else item
        val mediaItems = safeQueue.mapIndexed { index, raw ->
            val entry = if (index == startIndex) current else raw
            MediaItem.Builder().setUri(entry.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(MediaTitles.title(entry))
                        .setArtist(entry.artist.ifBlank { null })
                        .setAlbumTitle(entry.album.ifBlank { null })
                        .build()
                )
                .build()
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            player.shuffleModeEnabled = shuffle
            player.setMediaItems(mediaItems, startIndex, 0L)
            player.prepare()
            player.play()
        }
    }.start()
}

private fun filterMedia(
    source: List<LocalMediaItem>, query: String, newest: Boolean,
    favoritesOnly: Boolean, favorites: Set<String>, recentOnly: Boolean = false,
    recent: Set<String> = emptySet(), selectedFolderUri: String? = null,
    unwatchedOnly: Boolean = false, unwatched: Set<String> = emptySet()
): List<LocalMediaItem> {
    val filtered = source.filter {
        it.name.contains(query, ignoreCase = true) &&
            (!favoritesOnly || favorites.contains(it.uri.toString())) &&
            (!recentOnly || recent.contains(it.uri.toString())) &&
            (!unwatchedOnly || unwatched.contains(it.uri.toString())) &&
            (selectedFolderUri == null || MediaLibrary.isInFolder(it.uri, selectedFolderUri))
    }
    return if (newest) filtered.sortedByDescending { it.modified } else filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
}

@androidx.compose.runtime.Composable
private fun PageTitle(title: String, subtitle: String, colors: PlayerColors) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = colors.muted, fontSize = 12.sp)
    }
}

@androidx.compose.runtime.Composable
private fun Panel(
    skin: String, colors: PlayerColors,
    content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Column(
        Modifier.fillMaxWidth().background(colors.surface, skinShape(skin))
            .padding(if (skin == "retro") 10.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content
    )
}

@androidx.compose.runtime.Composable
private fun ActionButton(colors: PlayerColors, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(46.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background)
    ) { Text(label, fontWeight = FontWeight.SemiBold) }
}

@androidx.compose.runtime.Composable
private fun LibraryControls(
    query: String, onQuery: (String) -> Unit, newest: Boolean, onSort: (Boolean) -> Unit,
    favoritesOnly: Boolean, onFavorites: (Boolean) -> Unit,
    recentOnly: Boolean, onRecent: (Boolean) -> Unit,
    unwatchedOnly: Boolean, onUnwatched: (Boolean) -> Unit,
    folders: Set<String>, selectedFolderUri: String?, onFolder: (String?) -> Unit,
    colors: PlayerColors, showUnwatched: Boolean = true
) {
    OutlinedTextField(
        value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.search_by_name)) }, singleLine = true
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onSort(!newest) }) {
            Text(if (newest) stringResource(R.string.sort_oldest_first) else stringResource(R.string.sort_name_az), color = colors.accent)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { onRecent(!recentOnly) }) {
            Text(if (recentOnly) stringResource(R.string.all_files) else stringResource(R.string.recent_files), color = colors.accent)
        }
        TextButton(onClick = { onFavorites(!favoritesOnly) }) {
            Text(if (favoritesOnly) stringResource(R.string.all_files) else stringResource(R.string.favorites_only), color = colors.accent)
        }
        if (showUnwatched) {
            TextButton(onClick = { onUnwatched(!unwatchedOnly) }) {
                Text(if (unwatchedOnly) stringResource(R.string.all_files) else stringResource(R.string.unwatched_only), color = colors.accent)
            }
        }
    }
    if (folders.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { onFolder(null) }) {
                Text(
                    stringResource(R.string.all_folders),
                    color = if (selectedFolderUri == null) colors.text else colors.muted
                )
            }
            folders.sorted().forEach { folder ->
                TextButton(onClick = { onFolder(if (selectedFolderUri == folder) null else folder) }) {
                    Text(
                        MediaLibrary.folderLabel(folder),
                        color = if (selectedFolderUri == folder) colors.accent else colors.muted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun MediaList(
    items: List<LocalMediaItem>, favorites: Set<String>, colors: PlayerColors, skin: String,
    onPlay: (LocalMediaItem) -> Unit, onFavorite: (LocalMediaItem) -> Unit,
    grid: Boolean = false, feed: Boolean = false
) {
    if (items.isEmpty()) {
        Text("Файлы не найдены. Добавь папку в разделе «Обзор» и запусти сканирование.", color = colors.muted, fontSize = 12.sp)
    } else if (feed) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items.take(500).forEach { item ->
                Column(
                    Modifier.fillMaxWidth()
                        .background(colors.surface, skinShape(skin))
                        .clickable { onPlay(item) }
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        MediaArtwork(
                            item = item,
                            modifier = Modifier.fillMaxSize(),
                            accent = colors.accent,
                            surface = colors.raised
                        )
                        Text(
                            "▶",
                            color = Color.White,
                            fontSize = 28.sp,
                            modifier = Modifier.align(Alignment.Center)
                                .background(Color(0x99000000), RoundedCornerShape(50))
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        Text(
                            item.mimeType.substringAfter("/").uppercase(Locale.ROOT),
                            color = Color.White,
                            fontSize = 10.sp,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                MediaTitles.title(item),
                                color = colors.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                listOfNotNull(
                                    if (item.size > 0) formatBytes(item.size) else null,
                                    "Локальное видео"
                                ).joinToString(" · "),
                                color = colors.muted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { onFavorite(item) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)
                        ) {
                            Text(
                                if (favorites.contains(item.uri.toString())) "★" else "☆",
                                color = colors.accent,
                                fontSize = 21.sp
                            )
                        }
                    }
                }
            }
        }
    } else if (grid) {
        LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxWidth().heightIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            gridItems(items.take(500), key = { it.uri.toString() }) { item ->
                Column(Modifier.fillMaxWidth().background(colors.surface, skinShape(skin)).clickable { onPlay(item) }.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    MediaArtwork(item = item, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), accent = colors.accent, surface = colors.raised)
                    Text(MediaTitles.title(item), color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(if (item.size > 0) formatBytes(item.size) else null, item.mimeType.substringAfter("/").uppercase(Locale.ROOT)).joinToString(" · "), color = colors.muted, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { onFavorite(item) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(if (favorites.contains(item.uri.toString())) "★" else "☆", color = colors.accent, fontSize = 18.sp) }
                    }
                }
            }
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items.take(500), key = { it.uri.toString() }) { item ->
                Row(Modifier.fillMaxWidth().background(colors.surface, skinShape(skin)).clickable { onPlay(item) }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    MediaArtwork(item = item, modifier = Modifier.size(if (item.isVideo) 116.dp else 68.dp, 68.dp), accent = colors.accent, surface = colors.raised)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(MediaTitles.title(item), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val rowTags = MediaTitles.rememberTags(item)
                        Text(
                            if (item.isAudio) MediaTitles.subtitle(item, rowTags)
                            else listOfNotNull(MediaTitles.folderName(item).ifBlank { null }, if (item.size > 0) formatBytes(item.size) else null).joinToString(" · "),
                            color = colors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (item.isVideo) Text("ВИДЕО", color = colors.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("▶", color = colors.accent, fontSize = 17.sp)
                        TextButton(onClick = { onFavorite(item) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(if (favorites.contains(item.uri.toString())) "★" else "☆", color = colors.accent, fontSize = 19.sp) }
                    }
                }
            }
        }
    }
    if (items.size > 500) Text("Показаны первые 500 файлов. Уточни поиск.", color = colors.muted, fontSize = 11.sp)
}
private fun formatBytes(size: Long): String = when {
    size >= 1_073_741_824L -> String.format(Locale.US, "%.1f ГБ", size / 1_073_741_824.0)
    size >= 1_048_576L -> String.format(Locale.US, "%.1f МБ", size / 1_048_576.0)
    size >= 1024L -> String.format(Locale.US, "%.0f КБ", size / 1024.0)
    else -> "$size Б"
}

@androidx.compose.runtime.Composable
private fun MiniPlayback(
    colors: PlayerColors, title: String?, playing: Boolean,
    onOpen: () -> Unit, onToggle: () -> Unit, onStop: () -> Unit,
    modifier: Modifier = Modifier,
    artworkUri: android.net.Uri? = null,
    isVideo: Boolean = false
) {
    Row(
        modifier.fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (artworkUri != null) {
            MediaArtwork(
                item = LocalMediaItem(artworkUri, title ?: "", if (isVideo) "video/*" else "audio/*", 0L, 0L),
                modifier = Modifier.size(44.dp), accent = colors.accent, surface = colors.raised, corner = 6.dp
            )
        } else {
            Text("♫", color = colors.accent, fontSize = 22.sp)
        }
        Text(title ?: "Воспроизведение", color = colors.text, modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        androidx.compose.material3.IconButton(onClick = onToggle) {
            androidx.compose.material3.Icon(
                if (playing) androidx.compose.material.icons.Icons.Rounded.Pause else androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                if (playing) "Пауза" else "Играть", tint = colors.text
            )
        }
        androidx.compose.material3.IconButton(onClick = onStop) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Остановить", tint = colors.muted)
        }
    }
}