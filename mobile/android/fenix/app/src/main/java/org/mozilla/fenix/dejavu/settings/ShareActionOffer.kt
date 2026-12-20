/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.content.Context
import android.os.Bundle
import android.os.StrictMode
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import androidx.navigation.Navigation
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.UUID
import kotlin.math.roundToInt
import mozilla.components.support.base.log.logger.Logger
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.actions.CustomAction
import org.mozilla.fenix.dejavu.actions.DirectShare
import org.mozilla.fenix.dejavu.actions.RowAction
import org.mozilla.fenix.dejavu.actions.ShareTarget
import org.mozilla.fenix.dejavu.actions.namedShareScreens
import org.mozilla.fenix.dejavu.actions.queryShareScreens
import org.mozilla.fenix.dejavu.discover.NewThing
import org.mozilla.fenix.ext.components

/**
 * Offers to add a share action for an app held in the share sheet. Once the user agrees, the action is saved and put in
 * the browser's "More" menu, see [addShareAction], and a short message tells where to find it.
 *
 * @param label What the share sheet calls the app, for when the app can no longer be asked.
 * @param packageName Package of the app.
 * @param activityName The share screen of the app that was held.
 * @param toPerson Whether the user shared to one person in the app, from Android's share sheet.
 */
fun offerShareAction(
    context: Context,
    label: String,
    packageName: String,
    activityName: String,
    toPerson: Boolean = false,
) {
    val screens = queryShareScreens(context, packageName)
    val name = namedShareScreens(context, screens).firstOrNull { it.activityName == activityName }?.name ?: label
    val target = ShareTarget(packageName, activityName)
    // The action's buttons will show the app's icon, which the question shows too (#97).
    val iconSize = (OFFER_ICON_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
    val icon = context.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
        runCatching {
            screens.firstOrNull { it.activityInfo.name == activityName }?.loadIcon(context.packageManager)
                ?.toBitmap(iconSize, iconSize)?.toDrawable(context.resources)
        }.getOrNull()
    }
    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(name)
        .setIcon(icon)
        .setMessage(if (toPerson) R.string.dejavu_share_add_person_text else R.string.dejavu_share_add_to_actions_text)
        .setNegativeButton(R.string.dejavu_cancel, null)
        .setPositiveButton(R.string.dejavu_share_add_to_actions) { _, _ ->
            val action = addShareAction(context, name, target)
            val where = TAB_ACTIONS_PATH.joinToString(" › ") { context.getString(it) }
            val message = context.getString(R.string.dejavu_share_added, action.name, where)
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    // An app that opens a chat with one person can have an action that sends straight to them, picked in its editor.
    val activity = context as? FragmentActivity
    if (activity != null && DirectShare.of(context, packageName) != null) {
        dialog.setNeutralButton(R.string.dejavu_share_pick_person) { _, _ ->
            val action = addShareAction(context, name, target, newOne = true)
            runCatching {
                val navController = Navigation.findNavController(activity, R.id.container)
                // The share sheet is a dialog of its own, which the editor takes the place of.
                if (navController.currentDestination?.id == R.id.shareFragment) navController.popBackStack()
                // The editor is in the graph of the tab actions, which is entered first.
                navController.navigate(R.id.dejavu_tab_actions_graph)
                navController.navigate(
                    R.id.dejavuCustomActionFragment,
                    Bundle().apply { putString(DejavuCustomActionFragment.ARG_ACTION_ID, action.id) },
                )
            }.onFailure { Logger.warn("Opening the editor of a share action failed", it) }
        }
    }
    dialog.show()
}

private const val OFFER_ICON_SIZE_DP = 32

/** The settings screens the user goes through to the tab actions, where share actions are moved and edited. */
private val TAB_ACTIONS_PATH = listOf(
    R.string.dejavu_settings,
    R.string.preferences_customize,
    R.string.dejavu_settings_tab_actions,
)

/**
 * Saves a share action named [name] that shares to [target], unless one already does or [newOne] asks for another,
 * like one that will send to a person, and puts it at the end of the browser's "More" menu.
 *
 * @return The action, the new one or the one there was.
 */
fun addShareAction(context: Context, name: String, target: ShareTarget, newOne: Boolean = false): CustomAction {
    val settings = context.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
        DejavuSettings.get(context)
    }
    val action = settings.customActions.value.firstOrNull { it.share == target }?.takeUnless { newOne }
        ?: CustomAction.shareAction(UUID.randomUUID().toString(), name, target).also(settings::saveCustomAction)
    settings.addToMoreMenu(RowAction.keyOf(action.id))
    settings.markNewThingSeen(NewThing.SHARE_ACTION.key)
    return action
}
