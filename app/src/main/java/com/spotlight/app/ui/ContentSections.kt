package com.spotlight.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.content.*
import com.spotlight.app.ui.theme.LocalSpotlightPalette

@Composable
internal fun SectionStrip(section: SearchSection, select: (SearchSection) -> Unit) {
    val palette = LocalSpotlightPalette.current
    val outer = RoundedCornerShape(18.dp)
    val inner = RoundedCornerShape(14.dp)
    val density = LocalDensity.current
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }.coerceAtMost(620.dp)
    val showIcons = width >= 176.dp + 148.dp * density.fontScale
    val scroll = width < 76.dp + 159.dp * density.fontScale
    Row(
        Modifier.fillMaxWidth().clip(outer).background(palette.cardBackground)
            .border(1.dp, palette.cardBorder, outer).padding(4.dp)
            .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .selectableGroup(),
    ) {
        SearchSection.entries.forEach { item ->
            val active = item == section
            val color = if (active) palette.accent else palette.textSecondary
            Row(
                Modifier.then(if (scroll) Modifier.widthIn(min = 102.dp) else Modifier.weight(1f))
                    .clip(inner)
                    .then(if (active) Modifier.background(palette.accent.copy(alpha = 0.14f)) else Modifier)
                    .selectable(active, role = Role.Tab) { select(item) }
                    .heightIn(min = 40.dp).padding(horizontal = 3.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                val symbol = when (item) {
                    SearchSection.ALL -> R.drawable.ic_search
                    SearchSection.PHOTOS -> R.drawable.ic_photo
                    SearchSection.APPS -> R.drawable.ic_apps
                    SearchSection.SAVED -> R.drawable.ic_bookmark
                }
                if (showIcons) {
                    Icon(painterResource(symbol), null, Modifier.size(16.dp), tint = color)
                    Spacer(Modifier.width(4.dp))
                }
                Text(item.label, color = color, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Stable
internal class ContentDialogs {
    var managePhotos by mutableStateOf(false)
    var photo by mutableStateOf<Photo?>(null)
    var saved by mutableStateOf<SavedItem?>(null)
    var shared by mutableStateOf<SharedDocument?>(null)
    var clearSaved by mutableStateOf(false)
}

@Composable
internal fun LibraryDialogs(
    dialogs: ContentDialogs,
    model: SpotlightViewModel,
    status: LibraryStatus,
    draft: SharedDraft?,
    dismissWindow: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(status.error) {
        status.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            model.library.dismissError()
        }
    }
    PhotoPickerDialogs(model.library, status, dialogs)
    dialogs.photo?.let { photo ->
        PhotoPreview(
            photo, model.library, status.info.photos > 1,
            albumName = status.info.albums.firstOrNull { it.uri == photo.album }?.name,
            onSimilar = {
                model.select(SearchSection.PHOTOS)
                model.content.findSimilar(photo)
                dialogs.photo = null
            },
            onTag = { tag ->
                model.select(SearchSection.PHOTOS)
                model.onQueryChanged(tag)
                if (model.content.state.value.similarTo != null) model.content.findSimilar(null)
                dialogs.photo = null
            },
            onSaveText = {
                dialogs.photo = null
                model.editDraft(SharedDraft(photo.name.take(100), photo.text))
            },
            close = { dialogs.photo = null },
        )
    }
    dialogs.shared?.let { shared -> SharedDetail(shared, model) { dialogs.shared = null } }
    SavedDialogs(model, dialogs, draft, dismissWindow)
}

/** 全部分类只显示少量命中。进入相应分类后查看更多或管理内容。 */
internal fun LazyListScope.contentSections(
    state: SpotlightUiState,
    model: SpotlightViewModel,
    dialogs: ContentDialogs,
    results: ContentResults,
    status: LibraryStatus,
    actions: AppActions,
) {
    val tab = state.section
    val all = tab == SearchSection.ALL
    if (all && state.query.isBlank()) return
    if (tab == SearchSection.PHOTOS || all && results.photos.isNotEmpty()) {
        photoSection(state, results, model, dialogs, status)
    }
    if (tab == SearchSection.SAVED || all && results.saved.isNotEmpty()) {
        savedSection(state, results, model, dialogs, status)
    }
    if (tab == SearchSection.APPS || all && results.shared.isNotEmpty()) {
        appSection(state, results, model, dialogs, actions)
    }
    if (!all && results.more) {
        item("more") {
            SpotlightCard {
                TextButton(onClick = model.content::more, modifier = Modifier.fillMaxWidth()) {
                    Text("显示更多")
                }
            }
        }
    }
    if (results.failed) {
        item("personal_error") {
            EmptyState("读取个人内容失败", "请检查可用空间后重新打开")
        }
    }
}
