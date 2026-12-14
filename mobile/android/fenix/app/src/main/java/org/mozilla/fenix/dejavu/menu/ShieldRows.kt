/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.dejavu.ui.iconPainter

/**
 * A row of a card of the shield: [icon] in [iconTint], [text] on up to [textMaxLines] lines and a smaller [detail]
 * below it in [detailColor], and [trailing] at its end. A row with [onClick] can be tapped; [small] makes it a row that
 * adds to the one above it.
 */
@Suppress("LongParameterList")
@Composable
internal fun ShieldRow(
    @DrawableRes icon: Int,
    text: String,
    detail: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    detailColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    small: Boolean = false,
    textMaxLines: Int = TEXT_MAX_LINES,
    trailing: (@Composable () -> Unit)? = null,
) {
    ShieldRow(
        leading = {
            Icon(
                painter = iconPainter(icon),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(if (small) SMALL_ICON_SIZE else SHIELD_ROW_ICON_SIZE),
            )
        },
        text = text,
        detail = detail,
        detailColor = detailColor,
        onClick = onClick,
        small = small,
        textMaxLines = textMaxLines,
        trailing = trailing,
    )
}

@Suppress("LongParameterList")
@Composable
internal fun ShieldRow(
    leading: @Composable () -> Unit,
    text: String,
    detail: String? = null,
    detailColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    small: Boolean = false,
    textMaxLines: Int = TEXT_MAX_LINES,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (small) 0.dp else ROW_MIN_HEIGHT)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = if (small) 6.dp else 10.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(SHIELD_ROW_ICON_SIZE)) { leading() }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = if (small) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = textMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = detailColor,
                    maxLines = DETAIL_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            trailing != null -> {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
            onClick != null -> Icon(
                painter = iconPainter(iconsR.drawable.mozac_ic_chevron_right_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * A row of a card of the shield with a switch at its end, which [onChange] follows. A row that is not [enabled] does
 * [onDisabledClick] when tapped, which leads to where it can be changed.
 */
@Suppress("LongParameterList")
@Composable
internal fun SwitchShieldRow(
    @DrawableRes icon: Int,
    text: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean,
    iconTint: Color,
    onChange: (Boolean) -> Unit,
    onDisabledClick: (() -> Unit)? = null,
    showIcon: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN_HEIGHT)
            .then(
                if (enabled) {
                    Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                } else if (onDisabledClick != null) {
                    Modifier.clickable(onClick = onDisabledClick)
                } else {
                    Modifier
                },
            )
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(SHIELD_ROW_ICON_SIZE)) {
            if (showIcon) {
                Icon(
                    painter = iconPainter(icon),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(SHIELD_ROW_ICON_SIZE),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = DETAIL_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A row that shows or hides what follows it, with a chevron pointing down while it is hidden. */
@Composable
internal fun ExpandRow(text: String, expanded: Boolean, onClick: () -> Unit) {
    Column {
        RowDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 56.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Chevron(expanded)
        }
    }
}

@Composable
internal fun Chevron(expanded: Boolean) {
    val turn by animateFloatAsState(if (expanded) HALF_TURN else 0f, label = "chevron")
    Icon(
        painter = iconPainter(iconsR.drawable.mozac_ic_chevron_down_20),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp).rotate(turn),
    )
}

/** A small heading over a group of details. */
@Composable
internal fun SectionLabel(text: String, top: Dp = 14.dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = top, bottom = 4.dp),
    )
}

/**
 * A detail of the connection or the certificate: its [label], then its [value] at the end, with a smaller [detail]
 * below the value, in a monospaced font when [monospaceDetail]. [warns] marks a value that weakens the protection.
 */
@Composable
internal fun FactRow(
    label: String,
    value: String,
    detail: String? = null,
    warns: Boolean = false,
    monospaceDetail: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(LABEL_SHARE),
        )
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f - LABEL_SHARE)) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (warns) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
            )
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = if (monospaceDetail) FontFamily.Monospace else null,
                    color = if (warns) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

/** A detail too long for the end of a row, like a fingerprint, under its [label], in a font that keeps it aligned. */
@Composable
internal fun LongFactRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** What tapping a row does, at its end, like "Add". */
@Composable
internal fun ActionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
internal fun RowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

/** The size of the icon at the start of a row of the shield. */
internal val SHIELD_ROW_ICON_SIZE = 24.dp
private val SMALL_ICON_SIZE = 18.dp
private val ROW_MIN_HEIGHT = 56.dp
private const val TEXT_MAX_LINES = 2
private const val DETAIL_MAX_LINES = 3
private const val LABEL_SHARE = 0.4f
private const val DIVIDER_ALPHA = 0.5f
private const val HALF_TURN = 180f
