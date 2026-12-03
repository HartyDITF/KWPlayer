package fyi.kiyori.modernmediaplayer.feature.nowplaying

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import fyi.kiyori.modernmediaplayer.LocalMediaItem
import fyi.kiyori.modernmediaplayer.MediaArtwork
import fyi.kiyori.modernmediaplayer.MediaLibrary
import fyi.kiyori.modernmediaplayer.core.playback.PlaybackEqualizer
import fyi.kiyori.modernmediaplayer.feature.video.YtSeekBar
import fyi.kiyori.modernmediaplayer.feature.video.describe
import fyi.kiyori.modernmediaplayer.feature.video.formatPlayerTime
import fyi.kiyori.modernmediaplayer.loadArtworkBitmap
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Sheet { None, Queue, Equalizer, Info }

private val Muted = Color(0xFFB3B3B3)
private val SheetColor = Color(0xFF1E1E1E)
private val DarkEdge = Color(0xFF121212)

/**
 * Full screen music player: Spotify-like layout (cover tinted background, heart, shuffle and
 * repeat around a big white play button) with YouTube Music details (swipe the cover to change
 * track, "Next / Equalizer / About" tabs under the controls that open bottom sheets).
 */
@Composable
fun NowPlayingScreen(
    controller: MediaController?,
    fallbackTitle: String,
    accent: Color,
    background: Color = Color(0xFF101318),
    surface: Color = Color(0xFF1A1E26),
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var sheet by remember { mutableStateOf(Sheet.None) }
    BackHandler { if (sheet != Sheet.None) sheet = Sheet.None else onClose() }

    // ---- state mirrored from the controller ----
    var isPlaying by remember(controller) { mutableStateOf(controller?.isPlaying == true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPos by remember { mutableLongStateOf(0L) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var shuffle by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var currentItem by remember { mutableStateOf<MediaItem?>(null) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    var queueCount by remember { mutableIntStateOf(0) }
    var queueVersion by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var sleepEndAt by remember { mutableLongStateOf(0L) }
    var menuOpen by remember { mutableStateOf(false) }

    DisposableEffect(controller) {
        fun sync(p: Player) {
            isPlaying = p.isPlaying
            duration = p.duration.takeIf { it > 0L } ?: 0L
            position = p.currentPosition.coerceAtLeast(0L)
            buffered = p.bufferedPosition.coerceAtLeast(0L)
            repeatMode = p.repeatMode
            shuffle = p.shuffleModeEnabled
            speed = p.playbackParameters.speed
            currentItem = p.currentMediaItem
            currentIndex = p.currentMediaItemIndex
            queueCount = p.mediaItemCount
            tracks = p.currentTracks
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                sync(player)
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                    queueVersion++
                }
            }
        }
        controller?.let {
            sync(it)
            it.addListener(listener)
        }
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller, isPlaying) {
        val player = controller ?: return@LaunchedEffect
        while (isPlaying) {
            position = player.currentPosition.coerceAtLeast(0L)
            buffered = player.bufferedPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }
    LaunchedEffect(sleepEndAt) {
        if (sleepEndAt > 0L) {
            delay((sleepEndAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            controller?.pause()
            sleepEndAt = 0L
        }
    }

    val metadata = currentItem?.mediaMetadata
    val title = metadata?.title?.toString()?.takeIf { it.isNotBlank() } ?: fallbackTitle
    val artist = metadata?.artist?.toString()?.takeIf { it.isNotBlank() && it != "KW Player" } ?: "Локальный аудиофайл"
    val album = metadata?.albumTitle?.toString()?.takeIf { it.isNotBlank() }
    val uri: Uri? = currentItem?.localConfiguration?.uri ?: currentItem?.requestMetadata?.mediaUri

    var favorite by remember(uri) { mutableStateOf(uri != null && MediaLibrary.favorites(context).contains(uri.toString())) }

    // background tinted with the cover colour
    val tint by produceState(Color(0xFF3A3F4B), uri) {
        value = uri?.let { coverColor(context, it) } ?: Color(0xFF3A3F4B)
    }
    val animatedTint by animateColorAsState(tint, tween(700), label = "coverTint")
    val brush = Brush.verticalGradient(0f to animatedTint, 0.75f to DarkEdge, 1f to DarkEdge)

    // ---- reusable blocks ----
    val artworkBlock: @Composable (Modifier) -> Unit = { mod ->
        BoxWithConstraints(
            mod.pointerInput(controller) {
                var total = 0f
                val threshold = 70.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total > threshold) controller?.seekToPreviousMediaItem()
                        else if (total < -threshold) controller?.seekToNextMediaItem()
                    },
                    onHorizontalDrag = { _, dx -> total += dx }
                )
            },
            contentAlignment = Alignment.Center
        ) {
            val side = minOf(maxWidth, maxHeight)
            val coverScale by animateFloatAsState(if (isPlaying) 1f else 0.88f, tween(300), label = "coverScale")
            val coverModifier = Modifier.size(side).scale(coverScale)
            if (uri != null) {
                MediaArtwork(
                    item = LocalMediaItem(uri, title, "audio/unknown", 0L, 0L),
                    modifier = coverModifier,
                    accent = accent,
                    surface = Color(0xFF282828),
                    corner = 12.dp
                )
            } else {
                Box(coverModifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF282828)), contentAlignment = Alignment.Center) {
                    Text("♫", color = accent, fontSize = 88.sp, fontWeight = FontWeight.Light)
                }
            }
        }
    }

    val infoBlock: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(artist, album).joinToString(" • "),
                    color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = {
                uri?.let {
                    MediaLibrary.toggleFavorite(context, it.toString())
                    favorite = MediaLibrary.favorites(context).contains(it.toString())
                }
            }) {
                Icon(
                    if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (favorite) "Убрать из избранного" else "В избранное",
                    tint = if (favorite) accent else Color.White, modifier = Modifier.size(28.dp)
                )
            }
        }
    }

    val seekBlock: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            YtSeekBar(
                positionMs = if (scrubbing) scrubPos else position,
                durationMs = duration,
                bufferedMs = buffered,
                scrubbing = scrubbing,
                color = Color.White,
                bookmarks = emptyList(),
                markA = null,
                markB = null,
                onScrubStart = {
                    scrubbing = true
                    scrubPos = position
                },
                onScrub = { scrubPos = it },
                onScrubEnd = {
                    controller?.seekTo(it)
                    position = it
                    scrubbing = false
                }
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatPlayerTime(if (scrubbing) scrubPos else position), color = Muted, fontSize = 12.sp)
                Text(formatPlayerTime(duration), color = Muted, fontSize = 12.sp)
            }
        }
    }

    val controlsBlock: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { controller?.shuffleModeEnabled = !shuffle }) {
                Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (shuffle) accent else Color.White, modifier = Modifier.size(26.dp))
            }
            IconButton(onClick = { controller?.seekToPreviousMediaItem() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, "Предыдущий", tint = Color.White, modifier = Modifier.size(40.dp))
            }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Color.White)
                    .clickable { if (isPlaying) controller?.pause() else controller?.play() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (isPlaying) "Пауза" else "Играть", tint = Color.Black, modifier = Modifier.size(44.dp)
                )
            }
            IconButton(onClick = { controller?.seekToNextMediaItem() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, "Следующий", tint = Color.White, modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = {
                controller?.repeatMode = when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }) {
                Icon(
                    if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Повтор", tint = if (repeatMode == Player.REPEAT_MODE_OFF) Color.White else accent, modifier = Modifier.size(26.dp)
                )
            }
        }
    }

    val tabsBlock: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(Sheet.Queue to "ДАЛЕЕ", Sheet.Equalizer to "ЭКВАЛАЙЗЕР", Sheet.Info to "О ТРЕКЕ").forEach { (target, label) ->
                Text(
                    label, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { sheet = target }.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }

    Box(Modifier.fillMaxSize().background(brush)) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val landscape = maxWidth > maxHeight
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                // top bar
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ВОСПРОИЗВЕДЕНИЕ", color = Muted, fontSize = 10.sp, letterSpacing = 1.4.sp)
                        Text(
                            if (queueCount > 0) "Очередь · ${currentIndex + 1} из $queueCount" else "KW Player",
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, "Ещё", tint = Color.White)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { value ->
                                DropdownMenuItem(
                                    text = { Text("Скорость ${speedLabel(value)}" + if (speed == value) "  ✓" else "") },
                                    onClick = {
                                        controller?.setPlaybackSpeed(value)
                                        menuOpen = false
                                    }
                                )
                            }
                            listOf(15, 30, 60).forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text("Таймер сна: $minutes мин") },
                                    onClick = {
                                        sleepEndAt = SystemClock.elapsedRealtime() + minutes * 60_000L
                                        menuOpen = false
                                    }
                                )
                            }
                            if (sleepEndAt > 0L) {
                                DropdownMenuItem(text = { Text("Выключить таймер сна") }, onClick = {
                                    sleepEndAt = 0L
                                    menuOpen = false
                                })
                            }
                        }
                    }
                }

                if (landscape) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        artworkBlock(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp))
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                            infoBlock()
                            Spacer(Modifier.height(4.dp))
                            seekBlock()
                            controlsBlock()
                            tabsBlock()
                        }
                    }
                } else {
                    artworkBlock(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp))
                    infoBlock()
                    Spacer(Modifier.height(4.dp))
                    seekBlock()
                    Spacer(Modifier.height(4.dp))
                    controlsBlock()
                    Spacer(Modifier.height(4.dp))
                    tabsBlock()
                }
            }
        }

        // bottom sheets: queue, equalizer, about
        AnimatedVisibility(visible = sheet != Sheet.None, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { sheet = Sheet.None })
        }
        AnimatedVisibility(
            visible = sheet != Sheet.None,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                Surface(
                    Modifier.fillMaxWidth().height(maxHeight * 0.72f),
                    color = SheetColor,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                ) {
                    Column(Modifier.navigationBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when (sheet) {
                                    Sheet.Queue -> "Далее"
                                    Sheet.Equalizer -> "Эквалайзер"
                                    else -> "О треке"
                                },
                                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { sheet = Sheet.None }) { Icon(Icons.Rounded.Close, "Закрыть", tint = Color.White) }
                        }
                        when (sheet) {
                            Sheet.Queue -> QueueSheet(controller, currentIndex, queueCount, queueVersion, accent)
                            Sheet.Equalizer -> EqualizerSheet(accent)
                            Sheet.Info -> InfoSheet(title, artist, album, tracks)
                            Sheet.None -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSheet(controller: MediaController?, currentIndex: Int, count: Int, version: Int, accent: Color) {
    if (controller == null || count == 0) {
        Text("Очередь пуста.", color = Muted, modifier = Modifier.padding(20.dp))
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { listState.scrollToItem((currentIndex - 1).coerceAtLeast(0)) }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(List(count) { it }, key = { _, index -> "$version-$index" }) { _, index ->
            val item = if (index < controller.mediaItemCount) controller.getMediaItemAt(index) else return@itemsIndexed
            val itemTitle = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Трек ${index + 1}"
            val itemArtist = item.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() && it != "KW Player" }.orEmpty()
            val itemUri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
            val current = index == currentIndex
            Row(
                Modifier.fillMaxWidth()
                    .background(if (current) Color(0x22FFFFFF) else Color.Transparent)
                    .clickable {
                        controller.seekTo(index, 0L)
                        controller.play()
                    }
                    .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (itemUri != null) {
                    MediaArtwork(
                        item = LocalMediaItem(itemUri, itemTitle, "audio/unknown", 0L, 0L),
                        modifier = Modifier.size(46.dp), accent = accent, surface = Color(0xFF2A2A2A), corner = 6.dp
                    )
                } else {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A2A)))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        itemTitle, color = if (current) accent else Color.White, fontSize = 15.sp,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (itemArtist.isNotBlank()) Text(itemArtist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (current) {
                    Text("ИГРАЕТ", color = accent, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(end = 12.dp))
                } else {
                    IconButton(onClick = { controller.removeMediaItem(index) }) {
                        Icon(Icons.Rounded.Close, "Убрать из очереди", tint = Muted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualizerSheet(accent: Color) {
    var refresh by remember { mutableIntStateOf(0) }
    val bands = listOf(60, 230, 910, 3600, 8000, 14000).map { PlaybackEqualizer.nearestBand(it) }.filter { it >= 0 }.distinct()
    val range = PlaybackEqualizer.levelRange()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (bands.isEmpty()) {
            Text("Эквалайзер не поддерживается этим аудиовыходом.", color = Muted, fontSize = 13.sp)
        } else {
            bands.forEach { band ->
                androidx.compose.runtime.key(band, refresh) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val hz = PlaybackEqualizer.centerFrequency(band) / 1000
                        Text(if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц", color = Muted, modifier = Modifier.width(64.dp), fontSize = 12.sp)
                        Slider(
                            value = PlaybackEqualizer.level(band).toFloat(),
                            onValueChange = { PlaybackEqualizer.setLevel(band, it.toInt()); refresh++ },
                            valueRange = range.first.toFloat()..range.last.coerceAtLeast(range.first + 1).toFloat(),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                    }
                }
            }
            Text(
                "Сбросить", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable {
                    bands.forEach { PlaybackEqualizer.setLevel(it, 0) }
                    refresh++
                }.padding(vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun InfoSheet(title: String, artist: String, album: String?, tracks: Tracks) {
    val rows = buildList {
        add("Название" to title)
        add("Исполнитель" to artist)
        if (album != null) add("Альбом" to album)
        addAll(tracks.describe())
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { (name, value) ->
            Column {
                Text(name, color = Muted, fontSize = 12.sp)
                Text(value, color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

private fun speedLabel(speed: Float): String =
    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.'))
        .replace('.', ',') + "×"

/** Dark, saturated colour taken from the cover, used to tint the background like Spotify. */
private suspend fun coverColor(context: android.content.Context, uri: Uri): Color? {
    val source: Bitmap = loadArtworkBitmap(context, uri) ?: return null
    val small = Bitmap.createScaledBitmap(source, 16, 16, true)
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var weightSum = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until 16) for (x in 0 until 16) {
        val p = small.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        val w = hsv[1] * hsv[2] + 0.05
        r += android.graphics.Color.red(p) * w
        g += android.graphics.Color.green(p) * w
        b += android.graphics.Color.blue(p) * w
        weightSum += w
    }
    if (small !== source) small.recycle()
    if (weightSum <= 0.0) return null
    android.graphics.Color.RGBToHSV((r / weightSum).toInt(), (g / weightSum).toInt(), (b / weightSum).toInt(), hsv)
    hsv[1] = hsv[1].coerceAtMost(0.8f)
    hsv[2] = hsv[2].coerceIn(0.28f, 0.5f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
