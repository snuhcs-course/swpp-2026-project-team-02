package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

/** Shared settings section: white surface, icon/title and one spacing scale. */
@Composable
internal fun SettingsCard(icon: CalendarIcon, title: String, description: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), color = UiColors.Surface, shape = RoundedCornerShape(UiMetrics.CardRadius)) {
        Column(Modifier.padding(UiMetrics.CardInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CalendarIconGlyph(icon, UiColors.Ink, UiMetrics.IconSize)
                Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = UiMetrics.SectionTitle,
                    fontWeight = FontWeight.SemiBold, color = UiColors.Ink)
            }
            Text(description, fontSize = 12.sp, lineHeight = 20.sp, color = UiColors.Muted)
            content()
        }
    }
}

/** All settings actions share geometry; a chevron indicates opening another choice or screen. */
@Composable
internal fun SettingsActionButton(
    text: String, onClick: () -> Unit, enabled: Boolean = true, busy: Boolean = false,
    description: String? = null, value: String? = null, showChevron: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val available = enabled && !busy
    val ink = if (available) UiColors.Ink else UiColors.DisabledInk
    Surface(onClick = onClick, enabled = available,
        modifier = Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight).semantics(mergeDescendants = true) {
            if (description != null) contentDescription = description
        },
        shape = RoundedCornerShape(UiMetrics.ControlRadius),
        color = if (available) UiColors.Surface else UiColors.DisabledSurface,
        border = BorderStroke(1.dp, if (available) UiColors.Border else UiColors.DisabledSurface)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            leading?.invoke()
            Text(text, Modifier.weight(1f), fontSize = UiMetrics.Body, lineHeight = 20.sp,
                fontWeight = FontWeight.Medium, color = ink)
            value?.let { Text(it, fontSize = 11.sp, color = if (available) UiColors.Muted else ink) }
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = UiColors.Muted, strokeWidth = 2.dp)
            else if (showChevron) CalendarIconGlyph(CalendarIcon.Next, if (available) UiColors.Muted else ink, 18.dp)
        }
    }
}
