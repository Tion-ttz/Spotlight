package com.spotlight.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.core.ThemeMode
import com.spotlight.app.ui.theme.Dimen
import com.spotlight.app.ui.theme.LocalSpotlightPalette

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalSpotlightPalette.current
    Text(
        title, color = palette.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp).semantics { heading() },
    )
    Column(
        modifier = Modifier.fillMaxWidth().clip(Dimen.cardShape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, palette.cardBorder, Dimen.cardShape),
        content = content,
    )
}

@Composable
internal fun Line() {
    HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.7.dp, color = LocalSpotlightPalette.current.divider)
}

@Composable
internal fun SettingText(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val palette = LocalSpotlightPalette.current
    Column(modifier) {
        Text(title, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        if (subtitle.isNotBlank()) {
            Text(
                subtitle, color = palette.textTertiary, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
internal fun SwitchRow(title: String, checked: Boolean, subtitle: String = "", onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        SettingText(title, subtitle, Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun ValueRow(
    title: String,
    value: String = "",
    subtitle: String = "",
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalSpotlightPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        SettingText(title, subtitle, Modifier.weight(1f))
        if (value.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                value, fontSize = 14.sp, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
        }
        if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = palette.textTertiary, modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
internal fun ThemeSelector(mode: ThemeMode, onChange: (ThemeMode) -> Unit) {
    val palette = LocalSpotlightPalette.current
    val options = listOf(ThemeMode.SYSTEM to "跟随系统", ThemeMode.LIGHT to "浅色", ThemeMode.DARK to "深色")
    Row(
        Modifier.fillMaxWidth().padding(12.dp)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(14.dp))
            .selectableGroup().padding(4.dp),
    ) {
        options.forEach { (item, text) ->
            val selected = item == mode
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                    .then(if (selected) Modifier.background(MaterialTheme.colorScheme.surface) else Modifier)
                    .selectable(selected, role = Role.RadioButton) { onChange(item) }
                    .heightIn(min = 40.dp).padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) palette.accent else palette.textSecondary,
                )
            }
        }
    }
}

@Composable
internal fun OptionsDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: Int,
    dismiss: () -> Unit,
    choose: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                options.forEachIndexed { index, (label, description) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(selected == index, role = Role.RadioButton) { choose(index); dismiss() }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected == index, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        SettingText(label, description)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(message, Modifier.verticalScroll(rememberScrollState()), lineHeight = 22.sp) },
        confirmButton = { TextButton(onClick = { confirm(); dismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}
