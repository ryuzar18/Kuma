package com.ishar.kuma

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Draws the existing stroke icon set (ControlIcon) so Library and Player share one visual language. */
@Composable
fun KumaIcon(kind: String, modifier: Modifier = Modifier, tint: Color = KumaColors.Accent, size: Dp = 24.dp) {
    val drawable = remember(kind, tint) { ControlIcon(kind, tint.toArgb()) }
    Canvas(modifier.size(size)) {
        drawIntoCanvas { canvas ->
            drawable.setBounds(0, 0, this.size.width.toInt(), this.size.height.toInt())
            drawable.draw(canvas.nativeCanvas)
        }
    }
}

/** 48dp touch target around a 24dp icon, with a spoken label. */
@Composable
fun KumaIconButton(
    kind: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = KumaColors.Accent,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.semantics { contentDescription = description }) {
        KumaIcon(kind, tint = if (enabled) tint else tint.copy(alpha = 0.38f))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = KumaColors.Accent) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

/** One tappable action row used by every bottom sheet. */
@Composable
fun ActionRow(
    icon: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = if (danger) KumaColors.Danger else KumaColors.Accent
    val alpha = if (enabled) 1f else 0.4f
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KumaIcon(icon, tint = tint.copy(alpha = alpha))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = (if (danger) KumaColors.Danger else KumaColors.White).copy(alpha = alpha),
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = KumaColors.Muted)
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(KumaColors.AccentTint),
            contentAlignment = Alignment.Center,
        ) { KumaIcon("folder", size = 36.dp) }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = KumaColors.White)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = KumaColors.Muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}

@Composable
fun sortSummaryText(criterion: LibraryViewRules.Criterion, descending: Boolean): String =
    stringResource(
        R.string.sort_summary,
        stringResource(Formats.criterionTitleRes(criterion)),
        stringResource(Formats.directionRes(criterion, descending)),
    )
