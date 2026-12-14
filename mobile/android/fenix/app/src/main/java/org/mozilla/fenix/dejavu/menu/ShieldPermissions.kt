/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.permission.SitePermissions
import mozilla.components.support.ktx.kotlin.getOrigin
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.BuildConfig
import org.mozilla.fenix.R
import org.mozilla.fenix.components.components
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.DejavuMenuItem
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.settings.toggle
import org.mozilla.fenix.settings.trustpanel.store.AutoplayValue
import org.mozilla.fenix.settings.trustpanel.store.TrustPanelStore
import org.mozilla.fenix.settings.trustpanel.store.WebsitePermission
import org.mozilla.fenix.utils.Settings

/**
 * The permissions the site asked for or was given, each with a switch, and autoplay with its choices, as Firefox's
 * panel had them. A permission Android itself blocks for the app asks Android first.
 */
@Composable
internal fun PermissionsCard(tab: TabSessionState) {
    val context = LocalContext.current
    val fenix = components
    val scope = rememberCoroutineScope()
    val origin = remember(tab.content.url) { tab.content.url.getOrigin() }
    val private = tab.content.private
    var sitePermissions by remember { mutableStateOf<SitePermissions?>(null) }
    var androidChanges by remember { mutableIntStateOf(0) }
    LaunchedEffect(origin, private) {
        sitePermissions = origin?.let {
            withContext(Dispatchers.IO) { fenix.core.permissionStorage.findSitePermissionsBy(it, private) }
        }
    }
    val permissions = remember(sitePermissions, tab.content.permissionHighlights, androidChanges) {
        TrustPanelStore.createWebsitePermissionState(
            settings = fenix.settings,
            sitePermissions = sitePermissions,
            permissionHighlights = tab.content.permissionHighlights,
            isPermissionBlockedByAndroid = { !it.isAndroidPermissionGranted(context) },
        ).values.filter { it.isVisible }
    }
    val askAndroid = rememberAndroidPermissionAsker { androidChanges++ }
    if (permissions.isEmpty()) return

    fun save(updated: SitePermissions, isNew: Boolean) {
        sitePermissions = updated
        scope.launch {
            if (isNew) {
                fenix.core.permissionStorage.add(updated, private)
            } else {
                fenix.core.permissionStorage.updateSitePermissions(updated, private)
            }
            fenix.useCases.sessionUseCases.reload(tab.id)
        }
    }

    Column(modifier = Modifier.card()) {
        SectionLabel(stringResource(R.string.protection_panel_permissions_title), top = 12.dp)
        permissions.forEach { permission ->
            when (permission) {
                is WebsitePermission.Toggleable -> PermissionSwitchRow(permission) {
                    val current = sitePermissions
                    when {
                        permission.isBlockedByAndroid -> askAndroid(permission.deviceFeature.androidPermissionsList)
                        current != null -> save(current.toggle(permission.deviceFeature), isNew = false)
                    }
                }
                is WebsitePermission.Autoplay -> AutoplayRow(permission) { value ->
                    val current = sitePermissions
                    withAutoplay(current, origin, fenix.settings, value)?.let { save(it, isNew = current == null) }
                }
            }
        }
        Spacer(Modifier.size(4.dp))
    }
}

/**
 * The permissions of the site at [origin], [current] or the defaults of [settings] for a site without any yet, with
 * autoplay set to [value]; `null` without an origin.
 */
private fun withAutoplay(
    current: SitePermissions?,
    origin: String?,
    settings: Settings,
    value: AutoplayValue,
): SitePermissions? {
    val base = current ?: origin?.let { settings.getSitePermissionsCustomSettingsRules().toSitePermissions(it) }
    return base?.copy(autoplayAudible = value.autoplayAudibleStatus, autoplayInaudible = value.autoplayInaudibleStatus)
}

/** A permission of the site with its switch, which does [onToggle]; one Android blocks for the app says so. */
@Composable
private fun PermissionSwitchRow(permission: WebsitePermission.Toggleable, onToggle: () -> Unit) {
    val feature = permission.deviceFeature
    SwitchShieldRow(
        icon = feature.getIconId(),
        text = stringResource(feature.getLabelId()),
        detail = stringResource(
            when {
                permission.isBlockedByAndroid -> R.string.phone_feature_blocked_by_android
                permission.isEnabled -> R.string.preference_option_phone_feature_allowed
                else -> R.string.preference_option_phone_feature_blocked
            },
        ),
        checked = permission.isEnabled && !permission.isBlockedByAndroid,
        enabled = true,
        iconTint = MaterialTheme.colorScheme.onSurface,
        onChange = { onToggle() },
    )
}

/**
 * Asks Android for permissions the app lacks, calling [onGranted] once all are given. Where Android no longer asks,
 * as after the user refused for good, the app's page of Android's settings opens instead.
 */
@Composable
private fun rememberAndroidPermissionAsker(onGranted: () -> Unit): (Array<String>) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) {
            onGranted()
            return@rememberLauncherForActivityResult
        }
        val activity = context.findActivity() ?: return@rememberLauncherForActivityResult
        if (granted.keys.any { !ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }) {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", BuildConfig.APPLICATION_ID, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    return remember(launcher) { { permissions -> launcher.launch(permissions) } }
}

/** Autoplay on the site, its choice opening a menu of the others; picking another one does [onPick]. */
@Composable
private fun AutoplayRow(permission: WebsitePermission.Autoplay, onPick: (AutoplayValue) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ShieldRow(
        icon = permission.deviceFeature.getIconId(),
        text = stringResource(permission.deviceFeature.getLabelId()),
        detail = stringResource(permission.autoplayValue.title),
        iconTint = MaterialTheme.colorScheme.onSurface,
        onClick = { expanded = true },
        trailing = {
            Box {
                Icon(
                    painter = iconPainter(iconsR.drawable.mozac_ic_chevron_down_20),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DejavuDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    AutoplayValue.entries.forEach { value ->
                        DejavuMenuItem(
                            text = stringResource(value.title),
                            onClick = {
                                expanded = false
                                if (value != permission.autoplayValue) onPick(value)
                            },
                            leadingIcon = {
                                Icon(
                                    painter = iconPainter(iconsR.drawable.mozac_ic_checkmark_24),
                                    contentDescription = null,
                                    modifier = Modifier.alpha(if (value == permission.autoplayValue) 1f else 0f),
                                )
                            },
                        )
                    }
                }
            }
        },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
