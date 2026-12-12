package com.spotlight.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.search.AppEntry
import com.spotlight.app.search.Fuzzy
import com.spotlight.app.ui.theme.Dimen
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SectionHeader(
    text: String,
    detail: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = LocalSpotlightPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (detail != null) {
            Text(
                detail, color = if (onAction == null) palette.textTertiary else palette.accent,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(Dimen.rowShape)
                    .then(if (onAction != null) Modifier.clickable(role = Role.Button, onClick = onAction) else Modifier)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
internal fun SpotlightCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalSpotlightPalette.current
    Column(
        modifier.fillMaxWidth().clip(Dimen.cardShape)
            .background(palette.cardBackground)
            .border(1.dp, palette.cardBorder, Dimen.cardShape)
            // 卡片内点空白不关闭，也不向 TalkBack 暴露无意义的点击操作。
            .pointerInput(Unit) { detectTapGestures { } },
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotlightRow(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .combinedClickable(
                role = Role.Button, onClick = onClick, onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) "更多应用操作" else null,
            )
            .padding(horizontal = 15.dp, vertical = 10.dp),
        content = content,
    )
}

@Composable
internal fun DividerLine(startPadding: Int = 0) {
    Box(
        Modifier.fillMaxWidth().padding(start = startPadding.dp).height(0.7.dp)
            .background(LocalSpotlightPalette.current.divider),
    )
}

@Composable
internal fun Symbol(
    @DrawableRes icon: Int,
    tint: Color = LocalSpotlightPalette.current.accent,
    size: Dp = 36.dp,
) {
    Box(
        Modifier.size(size).background(tint.copy(alpha = 0.12f), RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(size * 0.57f))
    }
}

internal class AppActions(
    val revision: Int,
    val iconFor: (String) -> ImageBitmap?,
    val open: (AppEntry) -> Unit,
    val menu: (AppEntry) -> Unit,
)

@Composable
internal fun AppIcon(entry: AppEntry, actions: AppActions, size: Dp = Dimen.AppIcon) {
    val palette = LocalSpotlightPalette.current
    val shape = RoundedCornerShape(size * 0.26f)
    key(entry.packageName, actions.revision) {
        val bitmap by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) { actions.iconFor(entry.packageName) }
        }
        val image = bitmap
        if (image != null) {
            Image(
                image, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.size(size).clip(shape),
            )
        } else {
            Box(
                Modifier.size(size).background(palette.badgeBackground, shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(entry.label.take(1), color = palette.accent, fontSize = (size.value / 2.6).sp)
            }
        }
    }
}

@Composable
internal fun AppRow(entry: AppEntry, query: String, actions: AppActions, pinned: Boolean) {
    val palette = LocalSpotlightPalette.current
    SpotlightRow(onClick = { actions.open(entry) }, onLongClick = { actions.menu(entry) }) {
        AppIcon(entry, actions)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val label = remember(entry.label, query, palette.accent) {
                buildAnnotatedString {
                    append(entry.label)
                    for (range in Fuzzy.highlightRanges(query, entry.label)) {
                        addStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.Bold), range.first, range.last + 1)
                    }
                }
            }
            Text(
                label, color = palette.textPrimary, fontWeight = FontWeight.Medium, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                entry.packageName, color = palette.textTertiary, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (pinned) Icon(painterResource(R.drawable.ic_pin), "已固定", Modifier.size(16.dp), tint = palette.accent)
        IconButton(onClick = { actions.menu(entry) }) {
            Icon(Icons.Default.MoreVert, "更多操作，${entry.label}", tint = palette.textTertiary)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppGrid(apps: List<AppEntry>, actions: AppActions) {
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        Column(Modifier.padding(8.dp)) {
            apps.chunked(4).forEach { rowApps ->
                Row(Modifier.fillMaxWidth()) {
                    rowApps.forEach { app ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f).clip(Dimen.rowShape)
                                .combinedClickable(
                                    role = Role.Button,
                                    onClick = { actions.open(app) },
                                    onLongClick = { actions.menu(app) },
                                    onLongClickLabel = "更多应用操作",
                                ).padding(horizontal = 3.dp, vertical = 8.dp),
                        ) {
                            AppIcon(app, actions, 48.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                app.label, color = palette.textPrimary, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(4 - rowApps.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun Badge(text: String) {
    val palette = LocalSpotlightPalette.current
    Text(
        text, color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.background(palette.badgeBackground, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
internal fun LoadingRow(text: String) {
    val palette = LocalSpotlightPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Text(text, color = palette.textSecondary, fontSize = 14.sp)
    }
}

@Composable
internal fun EmptyState(title: String, hint: String) {
    val palette = LocalSpotlightPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 26.dp),
    ) {
        Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(hint, color = palette.textSecondary, fontSize = 13.sp)
    }
}
