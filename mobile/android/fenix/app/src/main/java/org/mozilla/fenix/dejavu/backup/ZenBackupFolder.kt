/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit

/**
 * The folder Zen backs up to, Restore Firefox, once the user picked it and a backup of Zen was in it, see
 * [ZenImporter.readFolder]. Kept with the settings of automatic backups, which belong to this phone, so restoring from
 * Zen again reads its newest backup right away.
 */
internal object ZenBackupFolder {
    private const val KEY_FOLDER = "zen_folder"

    /** The folder, or `null` before the user picked one. */
    fun get(context: Context): Uri? = prefs(context).getString(KEY_FOLDER, null)?.let(Uri::parse)

    /** Keeps [treeUri], and the right to read it, for the next time; lets go of the folder kept before. */
    fun set(context: Context, treeUri: Uri) {
        val old = get(context)
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        prefs(context).edit { putString(KEY_FOLDER, treeUri.toString()) }
        if (old != null && old != treeUri) release(context, old)
    }

    /** Forgets the folder, as when it can no longer be read. */
    fun forget(context: Context) {
        val old = get(context) ?: return
        prefs(context).edit { remove(KEY_FOLDER) }
        release(context, old)
    }

    // Not while automatic backups go to the same folder, which holds on to it too.
    private fun release(context: Context, treeUri: Uri) {
        if (treeUri == AutoBackup.status.value.folder) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(AutoBackup.PREFS_NAME, Context.MODE_PRIVATE)
}
