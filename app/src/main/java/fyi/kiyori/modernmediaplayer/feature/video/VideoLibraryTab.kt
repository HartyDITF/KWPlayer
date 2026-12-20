package fyi.kiyori.modernmediaplayer.feature.video

import fyi.kiyori.modernmediaplayer.MediaTitles
import fyi.kiyori.modernmediaplayer.feature.library.FolderBrowser
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fyi.kiyori.modernmediaplayer.LocalMediaItem
import fyi.kiyori.modernmediaplayer.MediaArtwork
import fyi.kiyori.modernmediaplayer.MediaLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

internal const val LAYOUT_FEED = 0
internal const val LAYOUT_LIST = 1
internal const val LAYOUT_GRID = 2
internal const val LAYOUT_FOLDERS = 3

internal const val QUICK_ALL = 0
internal const val QUICK_RECENT = 1
internal const val QUICK_FAVORITES = 2
internal const val QUICK_UNFINISHED = 3

/** Colours of the current skin, passed in so the tab follows every app theme. */
internal class VideoTabColors(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val accent: Color,
    val text: Color,
    val muted: Color
)

private val durationCache = LruCache<String, Long>(4000)
private val ProgressRed = Color(0xFFFF0000)

/**
 * Video tab styled after the YouTube home screen: search pill, filter chips, and the videos as
 * a feed (big cards), a list (thumbnail on the left) or a grid. [items] must already be
 * filtered and sorted by the caller. The whole tab is one lazy grid, so it scrolls smoothly
 * with any number of files.
 */
@Composable
internal fun VideoLibraryTab(
    items: List<LocalMediaItem>,
    totalVideos: Int,
    folders: List<String>,
    favorites: Set<String>,
    progress: Map<String, Pair<Long, Long>>,
    layout: Int,
    onLayout: (Int) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    quick: Int,
    onQuick: (Int) -> Unit,
    sortNewest: Boolean,
    onSortNewest: (Boolean) -> Unit,
    selectedFolder: String?,
    onFolder: (String?) -> Unit,
    colors: VideoTabColors,
    onPlay: (LocalMediaItem) -> Unit,
    onPlayQueue: (LocalMediaItem, List<LocalMediaItem>) -> Unit,
    onPlayAll: (List<LocalMediaItem>, Boolean) -> Unit,
    onFavorite: (LocalMediaItem) -> Unit,
    onOpenFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val folderLabels = remember(items, folders) {
        val labels = folders.associateWith { MediaLibrary.folderLabel(it) }
        items.associate { item ->
            val label: String? = folders.firstOrNull { MediaLibrary.isInFolder(item.uri, it) }?.let { labels[it] }
                ?: item.folder.substringAfterLast('/').ifEmpty { null }
            item.uri.toString() to label
        }
    }

    Column(modifier.fillMaxSize()) {
        // ---- search pill + layout switch ----
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchPill(query, onQuery, colors, Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            LayoutButton(Icons.Rounded.ViewAgenda, "Лента", layout == LAYOUT_FEED, colors) { onLayout(LAYOUT_FEED) }
            LayoutButton(Icons.Rounded.ViewList, "Список", layout == LAYOUT_LIST, colors) { onLayout(LAYOUT_LIST) }
            LayoutButton(Icons.Rounded.GridView, "Сетка", layout == LAYOUT_GRID, colors) { onLayout(LAYOUT_GRID) }
            LayoutButton(Icons.Rounded.Folder, "Папки", layout == LAYOUT_FOLDERS, colors) { onLayout(LAYOUT_FOLDERS) }
        }

        // ---- filter chips ----
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        ) {
            item { Chip("Все", quick == QUICK_ALL && selectedFolder == null, colors) { onQuick(QUICK_ALL); onFolder(null) } }
            item { Chip("Недавние", quick == QUICK_RECENT, colors) { onQuick(if (quick == QUICK_RECENT) QUICK_ALL else QUICK_RECENT) } }
            item { Chip("Избранное", quick == QUICK_FAVORITES, colors) { onQuick(if (quick == QUICK_FAVORITES) QUICK_ALL else QUICK_FAVORITES) } }
            item { Chip("Не досмотрено", quick == QUICK_UNFINISHED, colors) { onQuick(if (quick == QUICK_UNFINISHED) QUICK_ALL else QUICK_UNFINISHED) } }
            item { Chip(if (sortNewest) "Сначала новые" else "По имени А–Я", false, colors) { onSortNewest(!sortNewest) } }
            items(folders, key = { it }) { folder ->
                Chip(MediaLibrary.folderLabel(folder), selectedFolder == folder, colors) {
                    onFolder(if (selectedFolder == folder) null else folder)
                }
            }
            item { Chip("Открыть файл…", false, colors, onOpenFile) }
        }

        // ---- videos ----
        if (items.isEmpty()) {
            EmptyState(totalVideos == 0, query, colors)
        } else if (layout == LAYOUT_FOLDERS) {
            FolderBrowser(
                items = items, video = true, colors = colors,
                onPlay = onPlayQueue, onPlayAll = onPlayAll,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val feed = layout == LAYOUT_FEED
            val columns = when (layout) {
                LAYOUT_FEED -> GridCells.Adaptive(340.dp)
                LAYOUT_LIST -> GridCells.Adaptive(420.dp)
                else -> GridCells.Adaptive(160.dp)
            }
            LazyVerticalGrid(
                columns = columns,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (feed) 0.dp else 12.dp,
                    end = if (feed) 0.dp else 12.dp,
                    top = 2.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(if (feed) 22.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items, key = { it.uri.toString() }) { item ->
                    val key = item.uri.toString()
                    val card = VideoCardData(
                        item = item,
                        folder = folderLabels[key],
                        favorite = favorites.contains(key),
                        progress = progress[key]
                    )
                    when (layout) {
                        LAYOUT_FEED -> FeedCard(card, colors, onPlay, onFavorite)
                        LAYOUT_LIST -> ListCard(card, colors, onPlay, onFavorite)
                        else -> GridCard(card, colors, onPlay, onFavorite)
                    }
                }
            }
        }
    }
}

private class VideoCardData(
    val item: LocalMediaItem,
    val folder: String?,
    val favorite: Boolean,
    val progress: Pair<Long, Long>?
)

// ---------------------------------------------------------------- header parts

@Composable
private fun SearchPill(query: String, onQuery: (String) -> Unit, colors: VideoTabColors, modifier: Modifier) {
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colors.raised)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = colors.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Поиск по видео", color = colors.muted, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQuery("") }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "Очистить поиск", tint = colors.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun LayoutButton(icon: ImageVector, label: String, selected: Boolean, colors: VideoTabColors, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, label, tint = if (selected) colors.accent else colors.muted, modifier = Modifier.size(22.dp))
    }
}

/** YouTube chips: the selected one is inverted (text colour as background). */
@Composable
private fun Chip(label: String, selected: Boolean, colors: VideoTabColors, onClick: () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.text else colors.raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) colors.background else colors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun EmptyState(noVideosAtAll: Boolean, query: String, colors: VideoTabColors) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.VideoLibrary, null, tint = colors.muted, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            if (noVideosAtAll) "Видео пока нет" else if (query.isNotBlank()) "Ничего не найдено по запросу «$query»" else "В этом фильтре пусто",
            color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (noVideosAtAll) "Добавьте папку во вкладке «Обзор» и запустите сканирование."
            else "Измените запрос или снимите фильтр.",
            color = colors.muted, fontSize = 13.sp
        )
    }
}

// ---------------------------------------------------------------- cards

@Composable
private fun FeedCard(card: VideoCardData, colors: VideoTabColors, onPlay: (LocalMediaItem) -> Unit, onFavorite: (LocalMediaItem) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onPlay(card.item) }) {
        Thumbnail(card, colors, corner = 12.dp, large = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 0.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(colors.raised),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    (card.folder ?: MediaTitles.title(card.item)).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "▶",
                    color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    MediaTitles.title(card.item), color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp
                )
                Text(
                    metaLine(card, withFolder = true), color = colors.muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            CardMenu(card, colors, onPlay, onFavorite)
        }
    }
}

@Composable
private fun ListCard(card: VideoCardData, colors: VideoTabColors, onPlay: (LocalMediaItem) -> Unit, onFavorite: (LocalMediaItem) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onPlay(card.item) }, verticalAlignment = Alignment.Top) {
        Thumbnail(card, colors, corner = 8.dp, large = false, modifier = Modifier.width(168.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                MediaTitles.title(card.item), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(card.folder ?: "Локальное видео", color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(metaLine(card, withFolder = false), color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CardMenu(card, colors, onPlay, onFavorite)
    }
}

@Composable
private fun GridCard(card: VideoCardData, colors: VideoTabColors, onPlay: (LocalMediaItem) -> Unit, onFavorite: (LocalMediaItem) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onPlay(card.item) }) {
        Thumbnail(card, colors, corner = 10.dp, large = false, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    MediaTitles.title(card.item), color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp
                )
                Text(metaLine(card, withFolder = false), color = colors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            CardMenu(card, colors, onPlay, onFavorite, compact = true)
        }
    }
}

@Composable
private fun CardMenu(
    card: VideoCardData,
    colors: VideoTabColors,
    onPlay: (LocalMediaItem) -> Unit,
    onFavorite: (LocalMediaItem) -> Unit,
    compact: Boolean = false
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(if (compact) 28.dp else 40.dp)) {
            Icon(Icons.Rounded.MoreVert, "Меню", tint = colors.text, modifier = Modifier.size(if (compact) 18.dp else 22.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Воспроизвести") }, onClick = { open = false; onPlay(card.item) })
            DropdownMenuItem(
                text = { Text(if (card.favorite) "Убрать из избранного" else "В избранное") },
                onClick = { open = false; onFavorite(card.item) }
            )
        }
    }
}

/** 16:9 preview with duration badge, "favourite" star and the red watch-progress bar. */
@Composable
private fun Thumbnail(card: VideoCardData, colors: VideoTabColors, corner: Dp, large: Boolean, modifier: Modifier) {
    val knownDuration = card.progress?.second ?: 0L
    val duration by rememberDurationMs(card.item, knownDuration)
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(corner)).background(colors.raised)) {
        MediaArtwork(
            item = card.item,
            modifier = Modifier.fillMaxSize(),
            accent = colors.accent,
            surface = colors.raised,
            large = large,
            corner = 0.dp
        )
        if (card.favorite) {
            Text(
                "★", color = Color(0xFFFFD54F), fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        if (duration > 0L) {
            Text(
                formatPlayerTime(duration), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        val progress = card.progress
        if (progress != null && progress.second > 0L) {
            val fraction = (progress.first.toFloat() / progress.second.toFloat()).coerceIn(0f, 1f)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(ProgressRed))
            }
        }
    }
}

// ---------------------------------------------------------------- data helpers

@Composable
private fun rememberDurationMs(item: LocalMediaItem, known: Long): State<Long> {
    val context = LocalContext.current
    val key = item.uri.toString()
    return produceState(
        initialValue = known.takeIf { it > 0L } ?: durationCache.get(key) ?: 0L,
        key1 = key,
        key2 = known
    ) {
        if (value <= 0L) {
            val read = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, item.uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } catch (_: Exception) {
                    0L
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (read > 0L) {
                durationCache.put(key, read)
                value = read
            }
        }
    }
}

private fun metaLine(card: VideoCardData, withFolder: Boolean): String =
    listOfNotNull(
        if (withFolder) card.folder else null,
        if (card.item.size > 0L) formatSize(card.item.size) else null,
        relativeDate(card.item.modified)
    ).joinToString(" · ").ifBlank { "Локальное видео" }

private fun formatSize(size: Long): String = when {
    size >= 1_073_741_824L -> String.format(Locale.US, "%.1f ГБ", size / 1_073_741_824.0)
    size >= 1_048_576L -> String.format(Locale.US, "%.0f МБ", size / 1_048_576.0)
    size >= 1024L -> String.format(Locale.US, "%.0f КБ", size / 1024.0)
    else -> "$size Б"
}

private fun relativeDate(modified: Long): String? {
    if (modified <= 0L) return null
    val minutes = (System.currentTimeMillis() - modified) / 60_000L
    return when {
        minutes < 1L -> "только что"
        minutes < 60L -> "$minutes мин. назад"
        minutes < 60L * 24L -> "${minutes / 60L} ч. назад"
        minutes < 60L * 24L * 7L -> "${minutes / (60L * 24L)} дн. назад"
        minutes < 60L * 24L * 30L -> "${minutes / (60L * 24L * 7L)} нед. назад"
        minutes < 60L * 24L * 365L -> "${minutes / (60L * 24L * 30L)} мес. назад"
        else -> "${minutes / (60L * 24L * 365L)} г. назад"
    }
}
