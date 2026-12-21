/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import java.lang.ref.WeakReference
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import mozilla.components.feature.customtabs.isCustomTabIntent
import mozilla.components.support.utils.toSafeIntent
import org.mozilla.fenix.dejavu.browser.DejavuExternalLinkFragment
import org.mozilla.fenix.dejavu.containers.ContainerPick
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.shortcuts.WebsiteShortcuts

/**
 * Links from other apps that first ask where they open, when [DejavuSettings.externalLinkAsk] is on (#38). Instead of
 * opening the link right away, the intent that brought it waits here while [DejavuExternalLinkFragment] asks for a
 * workspace and a container; it then opens there through [ExternalLinkChoice]. Nothing of the link loads before the
 * user chose. Links that come while one is asked about wait their turn, the oldest first.
 */
object ExternalLinkAsk {
    // More links than this waiting at once come from an app sending them in a loop, not from the user.
    private const val MAX_WAITING = 20

    private val waiting = ArrayDeque<Intent>()
    private val _pending = MutableStateFlow<Intent?>(null)

    /** The intent of the link the user is asked about now, the oldest of those waiting. */
    val pending: StateFlow<Intent?> = _pending.asStateFlow()

    /**
     * Keeps [intent] to ask where its link opens, and returns `true`, when links ask and [intent] would open one in a
     * normal tab: a web address to view or a text shared with Dejavu. Private links, custom tabs, website shortcuts of
     * the home screen, which open where they were made (see [WebsiteShortcuts]), and the other intents go on as
     * before, and `false` is returned.
     */
    fun holds(context: Context, intent: Intent, private: Boolean): Boolean {
        if (private || !DejavuSettings.get(context).externalLinkAsk.value) return false
        val safe = intent.toSafeIntent()
        if (isCustomTabIntent(safe) || WebsiteShortcuts.isShortcut(intent)) return false
        val opensTab = when (safe.action) {
            Intent.ACTION_VIEW -> safe.data?.scheme?.lowercase() in WEB_SCHEMES
            Intent.ACTION_SEND -> !safe.getStringExtra(Intent.EXTRA_TEXT).isNullOrBlank()
            else -> false
        }
        if (opensTab) {
            synchronized(waiting) {
                if (waiting.size < MAX_WAITING) waiting.addLast(Intent(intent))
                _pending.value = waiting.firstOrNull()
            }
        }
        return opensTab
    }

    /** Takes the link asked about, which then no longer waits; the next one waiting is asked about after it. */
    fun take(): Intent? = synchronized(waiting) {
        waiting.removeFirstOrNull().also { _pending.value = waiting.firstOrNull() }
    }

    /**
     * Whether [intent], from another app, views an address that cannot open from another app, like `javascript:`,
     * `data:` or `mailto:`: only web addresses, files shared through a content provider and Dejavu's own links open.
     * The others only left an empty tab behind, so nothing opens.
     */
    fun opensNothing(intent: Intent, deepLinkScheme: String): Boolean {
        val safe = intent.toSafeIntent()
        if (safe.action != Intent.ACTION_VIEW) return false
        val scheme = safe.data?.scheme?.lowercase() ?: return false
        return scheme !in WEB_SCHEMES && scheme != CONTENT_SCHEME && scheme != deepLinkScheme.lowercase()
    }

    /** Shows [DejavuExternalLinkFragment] over [activity] whenever a link waits, while the activity is in front. */
    fun askWhenPending(activity: FragmentActivity) {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                pending.collect { showIfWaiting(activity) }
            }
        }
    }

    /** Shows [DejavuExternalLinkFragment] over [activity] if a link waits and the dialog does not show already. */
    fun showIfWaiting(activity: FragmentActivity) {
        val manager = activity.supportFragmentManager
        // A dialog asked for a moment ago is not in the manager yet, as showing it waits for the next frame.
        val askedHere = asking?.get() != null && askingIn?.get() === manager
        if (pending.value != null && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !askedHere && manager.findFragmentByTag(DejavuExternalLinkFragment.TAG) == null && !manager.isStateSaved
        ) {
            val dialog = DejavuExternalLinkFragment()
            asking = WeakReference(dialog)
            askingIn = WeakReference(manager)
            dialog.show(manager, DejavuExternalLinkFragment.TAG)
        }
    }

    /** Forgets [dialog], which is gone, and asks about the next link waiting over [activity], once it is gone. */
    fun dialogGone(dialog: DejavuExternalLinkFragment, activity: FragmentActivity?) {
        if (asking?.get() === dialog) asking = null
        activity?.window?.decorView?.post { showIfWaiting(activity) }
    }

    // The dialog asked for last, until it is gone, and the fragment manager of the screen it shows over.
    private var asking: WeakReference<DejavuExternalLinkFragment>? = null
    private var askingIn: WeakReference<FragmentManager>? = null

    private val WEB_SCHEMES = setOf("http", "https")
    private const val CONTENT_SCHEME = "content"
}

/**
 * Where the next link from another app opens, as chosen in [DejavuExternalLinkFragment]: it overrides the workspace and
 * the container chosen in settings once, see [WorkspaceContainerMiddleware], and is dropped when it expires.
 */
object ExternalLinkChoice {
    private const val LIFETIME_MS = 10_000L

    /**
     * @property workspaceId The workspace the link opens in.
     * @property pick Its container, or `null` for the one of the workspace.
     */
    internal class Choice(val workspaceId: String, val pick: ContainerPick?, val expiresAt: Long)

    @Volatile
    private var choice: Choice? = null

    fun set(workspaceId: String, pick: ContainerPick?) {
        choice = Choice(workspaceId, pick, expiresAt = SystemClock.elapsedRealtime() + LIFETIME_MS)
    }

    /** Returns and forgets the choice, if it has not expired. */
    internal fun consume(): Choice? {
        val current = choice ?: return null
        choice = null
        return current.takeIf { SystemClock.elapsedRealtime() < current.expiresAt }
    }
}
