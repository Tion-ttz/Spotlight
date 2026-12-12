package com.spotlight.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.content.*
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal fun LazyListScope.photoSection(
    state: SpotlightUiState,
    results: ContentResults,
    model: SpotlightViewModel,
    dialogs: ContentDialogs,
    status: LibraryStatus,
) {
    val all = state.section == SearchSection.ALL
    val manage = { dialogs.managePhotos = true }
    val count = status.info.photos
    if (all) {
        item("photo_hits") {
            SectionHeader("照片", "查看全部") { model.select(SearchSection.PHOTOS) }
            if (results.photos.size == 1) PhotoMatch(results.photos.single(), state.query, dialogs)
            else PhotoRow(results.photos, dialogs)
        }
        return
    }
    item("photo_tools") {
        if (!status.ready) {
            SpotlightCard { LoadingRow("正在读取照片索引…") }
        } else if (count == 0 && !status.running) {
            PhotoWelcome(manage)
        } else {
            SectionHeader(if (results.similarTo == null) "我的照片 · $count" else "相似照片", "添加与管理", manage)
            if (status.running || status.info.queued > 0 || status.info.incomplete > 0) {
                SpotlightCard { PhotoProgress(status, model.library) }
                Spacer(Modifier.height(8.dp))
            }
            if (results.similarTo != null) {
                SpotlightCard {
                    SpotlightRow(onClick = { model.content.findSimilar(null) }) {
                        PhotoImage(
                            results.similarTo, 160, Modifier.size(46.dp).clip(RoundedCornerShape(11.dp)), ContentScale.Crop,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("按画面与标签排序", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(
                                results.similarTo.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                                color = LocalSpotlightPalette.current.textSecondary,
                            )
                        }
                        Text("退出相似搜索", color = LocalSpotlightPalette.current.accent, fontSize = 13.sp)
                    }
                }
            } else if (state.query.isBlank() && status.info.suggestions.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    status.info.suggestions.forEach { hint ->
                        SuggestionChip(
                            onClick = { model.onQueryChanged(hint) },
                            label = { Text(hint) },
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                containerColor = LocalSpotlightPalette.current.cardBackground,
                            ),
                            border = null,
                        )
                    }
                }
            }
        }
    }
    val groups = results.photos.chunked(3)
    items(groups.size, key = { "images:" + groups[it].first().uri }) { row ->
        if (results.photos.size == 1) {
            PhotoMatch(results.photos.single(), if (results.similarTo == null) state.query else "", dialogs)
        } else PhotoRow(groups[row], dialogs)
    }
    if (count > 0 && results.photos.isEmpty() && !results.failed) {
        item("no_photos") {
            when {
                results.localLoading -> SpotlightCard { LoadingRow("正在查找照片…") }
                results.similarTo != null -> EmptyState("没有找到画面接近的照片", "添加更多照片，或等图片识别完成")
                else -> EmptyState("没有找到照片", "试试文件名、图中文字、物体或日期，例如「昨天 蓝色」")
            }
        }
    }
}

@Composable
private fun PhotoWelcome(manage: () -> Unit) {
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Symbol(R.drawable.ic_scan, size = 48.dp)
            Text("记得画面，就能找图", fontWeight = FontWeight.SemiBold, fontSize = 21.sp, color = palette.textPrimary)
            Text(
                "搜「上周 海边」找回旅行照片，或输入「取件码」找一张截图。点开照片还能复制文字、找相似图片。",
                color = palette.textSecondary, fontSize = 14.sp, lineHeight = 22.sp,
            )
            Button(onClick = manage, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text("添加照片或文件夹")
            }
            Text("仅索引你选择的内容，文字和标签保存在本机。", fontSize = 12.sp, color = palette.textTertiary)
        }
    }
}

@Composable
internal fun PhotoProgress(status: LibraryStatus, library: PersonalLibrary) {
    val info = status.info
    val running = status.running
    val title = when {
        status.stopping -> "正在完成当前图片…"
        running && status.total == 0 -> "正在读取文件…"
        running -> "本机识别  ${status.processed} / ${status.total}"
        info.queued > 0 -> "还有 ${info.queued} 张待识别"
        else -> "${info.incomplete} 张未能完整识别"
    }
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton(
                enabled = !status.stopping,
                onClick = {
                    when {
                        running -> library.pause()
                        info.queued > 0 -> library.resume()
                        else -> library.retry()
                    }
                },
            ) { Text(if (running) "暂停" else if (info.queued > 0) "继续" else "重试") }
        }
        if (running && status.total > 0) {
            LinearProgressIndicator(
                progress = { status.processed.toFloat() / status.total },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun PhotoMatch(photo: Photo, query: String, dialogs: ContentDialogs) {
    val palette = LocalSpotlightPalette.current
    val terms = remember(query) { PhotoQuery.parse(query).terms }
    val snippet = remember(photo.text, terms) { excerpt(photo.text, terms, before = 6) }
    val matchingTags = remember(photo.tags, terms) {
        terms.mapNotNull { term -> photo.tags.firstOrNull { term in searchable(it) } }.distinct()
    }
    SpotlightCard {
        SpotlightRow(onClick = { dialogs.photo = photo }) {
            PhotoImage(photo, 360, Modifier.size(86.dp).clip(RoundedCornerShape(12.dp)), ContentScale.Crop)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    photo.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = palette.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (snippet.highlight == null) photo.dateLabel else "${photo.dateLabel} · 图中文字",
                    fontSize = 12.sp, color = palette.textTertiary,
                )
                if (snippet.highlight != null) {
                    Text(
                        snippet.annotated(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = palette.textSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                } else {
                    val labels = matchingTags.ifEmpty { photoSuggestions(listOf(photo.tags)).take(3) }
                    if (labels.isNotEmpty()) {
                        Text(labels.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp, color = palette.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoRow(photos: List<Photo>, dialogs: ContentDialogs) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        photos.forEach { photo ->
            key(photo.uri) {
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button, onClickLabel = "查看照片") { dialogs.photo = photo },
                ) {
                    PhotoImage(photo, 360, Modifier.fillMaxSize(), ContentScale.Crop)
                }
            }
        }
        repeat(3 - photos.size) { Spacer(Modifier.weight(1f)) }
    }
}

private val decodes = Semaphore(3)

@Composable
internal fun PhotoImage(photo: Photo, size: Int, modifier: Modifier, scale: ContentScale) {
    val context = LocalContext.current
    val palette = LocalSpotlightPalette.current
    var failed by remember(photo.uri, photo.date) { mutableStateOf(false) }
    var image by remember(photo.uri, photo.date, size) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(photo.uri, photo.date, size) {
        failed = false
        image = try {
            decodes.withPermit {
                withContext(Dispatchers.IO) {
                    readImage(context.contentResolver, Uri.parse(photo.uri), size).bitmap
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            null
        }
    }
    Box(modifier.background(palette.badgeBackground), contentAlignment = Alignment.Center) {
        val bitmap = image
        when {
            bitmap != null -> Image(bitmap.asImageBitmap(), photo.name, Modifier.fillMaxSize(), contentScale = scale)
            failed -> Text("原图不可用", fontSize = 12.sp, color = palette.textSecondary)
            else -> Icon(painterResource(R.drawable.ic_photo), photo.name, tint = palette.textTertiary)
        }
    }
}
