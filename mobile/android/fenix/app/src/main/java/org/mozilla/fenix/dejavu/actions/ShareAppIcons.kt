/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.actions

import android.content.Context
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.fenix.dejavu.ui.IconTaps
import org.mozilla.fenix.dejavu.ui.TapIcon
import org.mozilla.fenix.dejavu.ui.iconPainter

/**
 * The icons of the apps share actions send to, which the buttons of share actions show instead of Share's (#97). Each
 * is read from Android once, as the share sheet shows it, and kept while Dejavu runs.
 */
internal object ShareAppIcons {
    private val icons = LruCache<String, ImageBitmap>(MAX_ICONS)

    fun cached(target: ShareTarget): ImageBitmap? = icons.get(target.key)

    /** The icon of the share screen of [target], or of its app, or `null` when the app is gone. */
    suspend fun load(context: Context, target: ShareTarget): ImageBitmap? = withContext(Dispatchers.IO) {
        icons.get(target.key)?.let { return@withContext it }
        val packageManager = context.packageManager
        val drawable = runCatching {
            queryShareScreens(context, target.packageName)
                .firstOrNull { it.activityInfo.name == target.activityName }
                ?.loadIcon(packageManager)
                ?: packageManager.getApplicationIcon(target.packageName)
        }.getOrNull() ?: return@withContext null
        val size = (ICON_SIZE.value * context.resources.displayMetrics.density).roundToInt()
        runCatching { drawable.toBitmap(size, size).asImageBitmap() }.getOrNull()?.also { icons.put(target.key, it) }
    }

    private val ShareTarget.key: String
        get() = "$packageName/$activityName"

    private const val MAX_ICONS = 32

    // As big as the biggest place shows it, the circle of a dialog's title.
    private val ICON_SIZE = 40.dp
}

/** The app this action shares to, `null` when it is not a share action. */
val RowAction.shareTarget: ShareTarget?
    get() = when (this) {
        is RowAction.BuiltIn -> ShareTarget.WhatsApp.takeIf { action == TabAction.WHATSAPP }
        is RowAction.Custom -> action.share
    }

/** The icon of the app [target] shares to, `null` without a target, while it loads, or when its app is gone. */
@Composable
fun rememberShareAppIcon(target: ShareTarget?): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    var icon by remember(target) { mutableStateOf(target?.let(ShareAppIcons::cached)) }
    LaunchedEffect(target) {
        if (target != null && icon == null) icon = ShareAppIcons.load(context, target)
    }
    return icon
}

/**
 * How the buttons of an action draw its icon: [painter], tinted like the other icons of their place, or for a share
 * action, the icon of the app it shares to, in its own colors.
 */
@Stable
class ActionPainter internal constructor(val painter: Painter, val isAppIcon: Boolean) {
    /** The tint of [painter] where the other icons are [color]: none for an app's icon. */
    fun tint(color: Color): Color = if (isAppIcon) Color.Unspecified else color
}

/** The [ActionPainter] of an action whose icon is [icon], or the icon of the app [share] when it shares to one. */
@Composable
fun rememberActionPainter(@DrawableRes icon: Int, share: ShareTarget?): ActionPainter {
    val app = rememberShareAppIcon(share)
    val drawable = iconPainter(icon)
    return remember(app, drawable) {
        if (app != null) {
            ActionPainter(BitmapPainter(app), isAppIcon = true)
        } else {
            ActionPainter(drawable, isAppIcon = false)
        }
    }
}

/** The icon of an action: [icon] tinted [tint], or the icon of the app [share] when it shares to one. */
@Composable
fun ActionIcon(
    @DrawableRes icon: Int,
    share: ShareTarget?,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val action = rememberActionPainter(icon, share)
    Icon(
        painter = action.painter,
        contentDescription = contentDescription,
        tint = action.tint(tint),
        modifier = modifier,
    )
}

/** [TapIcon] for an action, which shows the icon of the app [share] instead when it shares to one, still. */
@Composable
fun ActionTapIcon(
    @DrawableRes icon: Int,
    share: ShareTarget?,
    taps: IconTaps,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val app = rememberShareAppIcon(share)
    if (app != null) {
        Image(bitmap = app, contentDescription = contentDescription, modifier = modifier)
    } else {
        TapIcon(icon = icon, taps = taps, tint = tint, modifier = modifier, contentDescription = contentDescription)
    }
}
