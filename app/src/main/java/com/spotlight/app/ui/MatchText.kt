package com.spotlight.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.spotlight.app.content.MatchExcerpt
import com.spotlight.app.ui.theme.LocalSpotlightPalette

@Composable
internal fun MatchExcerpt.annotated(): AnnotatedString {
    val accent = LocalSpotlightPalette.current.accent
    return buildAnnotatedString {
        append(text)
        highlight?.let {
            addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), it.first, it.last + 1)
        }
    }
}
