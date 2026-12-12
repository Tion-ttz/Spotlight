package com.spotlight.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.content.Album
import com.spotlight.app.content.LibraryStatus
import com.spotlight.app.content.PersonalLibrary
import com.spotlight.app.content.Photo
import com.spotlight.app.content.QUEUED
import com.spotlight.app.content.UNAVAILABLE
import com.spotlight.app.content.firstWebAddress
import com.spotlight.app.content.photoSuggestions
import com.spotlight.app.settings.ConfirmDialog
import com.spotlight.app.settings.SettingText
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import kotlinx.coroutines.launch

/** 与搜索窗口一起注册，系统选择器在旋转或重建后仍有稳定的返回目标。 */
@Composable
internal fun PhotoPickerDialogs(library: PersonalLibrary, status: LibraryStatus, dialogs: ContentDialogs) {
    val context = LocalContext.current
    fun close() { dialogs.managePhotos = false }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            library.importPictures(uris)
            close()
        }
    }
    val album = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            library.importAlbum(uri)
            close()
        }
    }
    fun launchPicker(action: () -> Unit) {
        runCatching(action).onFailure {
            Toast.makeText(context, "没有可用的文件选择器", Toast.LENGTH_SHORT).show()
        }
    }
    if (dialogs.managePhotos) {
        PhotoManager(
            library, status, ::close,
            openFiles = { launchPicker { photos.launch(arrayOf("image/*")) } },
            openFolder = {
                // 从公共图片目录开始浏览，选择器仍由系统控制，用户决定授权哪一个文件夹。
                val pictures = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Pictures")
                launchPicker { album.launch(pictures) }
            },
        )
    }
}

@Composable
private fun PhotoManager(
    library: PersonalLibrary,
    status: LibraryStatus,
    close: () -> Unit,
    openFiles: () -> Unit,
    openFolder: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var clear by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Album?>(null) }
    val info = status.info
    val available = !status.running
    AlertDialog(
        onDismissRequest = close,
        title = { Text("照片索引") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "只读取你选择的图片或文件夹中的图片，不含子目录。文件夹有新图时，点「刷新文件夹」。",
                    fontSize = 14.sp, lineHeight = 21.sp,
                )
                if (available) {
                    SpotlightRow(onClick = openFiles) {
                        Symbol(R.drawable.ic_photo)
                        Spacer(Modifier.width(12.dp))
                        SettingText("选择照片", "可多选")
                    }
                    SpotlightRow(onClick = openFolder) {
                        Symbol(R.drawable.ic_folder)
                        Spacer(Modifier.width(12.dp))
                        SettingText("添加文件夹", "例如相机、截屏或应用保存的图片")
                    }
                } else PhotoProgress(status, library)
                if (info.albums.isNotEmpty()) {
                    HorizontalDivider()
                    for (item in info.albums) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.name, modifier = Modifier.weight(1f), fontSize = 14.sp)
                            IconButton(enabled = available, onClick = { remove = item }) {
                                Icon(Icons.Default.Delete, "移除文件夹${item.name}")
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { library.refreshAlbums(); close() },
                        enabled = available, modifier = Modifier.fillMaxWidth(),
                    ) { Text("刷新文件夹") }
                }
                if (info.photos > 0 || info.albums.isNotEmpty()) {
                    TextButton(onClick = { clear = true }, enabled = available) {
                        Text("清空照片索引（${info.photos} 张）", color = MaterialTheme.colorScheme.error)
                    }
                }
                Text(
                    "图片在设备上识别。文件名、日期、画面特征、标签和文字只存本机。清空索引会释放读取权限，原图保留。" +
                        "云盘可能下载所选图片。Google ML Kit 可能收集设备及性能统计。",
                    fontSize = 12.sp, lineHeight = 18.sp, color = LocalSpotlightPalette.current.textTertiary,
                )
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } },
    )
    val deleting = remove
    if (clear || deleting != null) {
        fun dismiss() { clear = false; remove = null }
        ConfirmDialog(
            if (deleting == null) "清空照片索引？" else "移除「${deleting.name}」？",
            "会移除对应的识别记录并释放读取权限。原图和文字收藏会保留。",
            "移除", ::dismiss,
        ) {
            scope.launch {
                val done = if (deleting == null) library.clearPhotos() else library.removeAlbum(deleting)
                if (done) close()
            }
        }
    }
}

@Composable
internal fun PhotoPreview(
    photo: Photo,
    library: PersonalLibrary,
    canCompare: Boolean,
    albumName: String?,
    onSimilar: () -> Unit,
    onTag: (String) -> Unit,
    onSaveText: () -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalSpotlightPalette.current
    var remove by remember { mutableStateOf(false) }
    var expanded by remember(photo.uri) { mutableStateOf(false) }
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Text(
                photo.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PhotoImage(
                    photo, 1280,
                    Modifier.fillMaxWidth().height((height * 0.32f).coerceIn(128.dp, 300.dp))
                        .clip(RoundedCornerShape(15.dp)), ContentScale.Fit,
                )
                Text(
                    listOfNotNull(photo.dateLabel, albumName).joinToString(" · "),
                    fontSize = 13.sp, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val tags = remember(photo.tags) { photoSuggestions(listOf(photo.tags)) }
                if (tags.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tags.forEach { tag -> SuggestionChip(onClick = { onTag(tag) }, label = { Text(tag) }) }
                    }
                }
                if (canCompare && photo.signature.isNotEmpty()) {
                    OutlinedButton(onClick = onSimilar, modifier = Modifier.fillMaxWidth()) {
                        Icon(painterResource(R.drawable.ic_similar), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("找相似图片")
                    }
                }
                when {
                    photo.text.isNotBlank() -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(if (expanded) "收起文字" else "查看文字")
                            }
                            TextButton(onClick = { copyToClipboard(context, photo.text) }) { Text("复制图中文字") }
                        }
                        if (expanded) {
                            remember(photo.text) { firstWebAddress(photo.text) }?.let { WebLinkButton(it) }
                            OutlinedButton(onClick = onSaveText, modifier = Modifier.fillMaxWidth()) {
                                Text("编辑并收藏文字")
                            }
                            SelectionContainer { Text(photo.text, fontSize = 14.sp, lineHeight = 22.sp) }
                        }
                    }
                    photo.state == QUEUED -> Text("等待识别。完成后重新打开查看。")
                    photo.state == UNAVAILABLE -> Text("原图暂时无法读取，请检查文件或重新选择。")
                }
                TextButton(onClick = { remove = true }) {
                    Text("从索引移除", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(photo.uri), "image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (runCatching { context.startActivity(intent) }.isFailure) {
                    Toast.makeText(context, "暂无可打开原图的应用，或文件已移动", Toast.LENGTH_SHORT).show()
                }
            }) { Text("打开原图") }
        },
        dismissButton = { TextButton(onClick = close) { Text("关闭") } },
    )
    if (remove) {
        val note = if (photo.album.isEmpty()) "" else "图片仍在已添加的文件夹里，刷新该文件夹时会重新导入。"
        ConfirmDialog("移除这张照片的索引？", "原图会保留。$note", "移除", { remove = false }) {
            scope.launch { if (library.removePhoto(photo)) close() }
        }
    }
}
