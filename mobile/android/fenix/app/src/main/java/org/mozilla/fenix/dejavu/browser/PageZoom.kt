/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.concurrent.ConcurrentHashMap
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.EngineSession
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import org.mozilla.fenix.dejavu.history.WorkspaceHistory

/** Full-page zoom per host. Private, temporary and history-free tabs keep their changes only until closed. */
internal class PageZoom(
    private val preferences: SharedPreferences,
    private val isTemporary: (String) -> Boolean,
    private val applyZoom: (EngineSession, Int) -> Unit = { session, percent ->
        (session as? GeckoEngineSession)?.setPageZoom(percent)
    },
) : Middleware<BrowserState, BrowserAction> {
    private data class Site(val host: String, val temporaryTab: String?)

    private val temporary = ConcurrentHashMap<Site, Int>()

    private fun site(tab: TabSessionState): Site? {
        val uri = tab.content.url.toUri()
        if (uri.scheme != "https" && uri.scheme != "http") return null
        val host = uri.host?.trimEnd('.')?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val transient = tab.content.private || tab.contextId?.let(isTemporary) == true || WorkspaceHistory.isOff(tab.id)
        return Site(host, tab.id.takeIf { transient })
    }

    fun percent(tab: TabSessionState): Int? =
        site(tab)?.let { site ->
            if (site.temporaryTab != null) {
                temporary[site] ?: DEFAULT
            } else {
                preferences.getInt(PREFIX + site.host, DEFAULT).takeIf { it in LEVELS } ?: DEFAULT
            }
        }

    fun set(state: BrowserState, tab: TabSessionState, percent: Int) {
        val target = site(tab) ?: return
        if (percent !in LEVELS || state.findTab(tab.id)?.let(::site) != target) return
        if (target.temporaryTab != null) {
            if (percent == DEFAULT) temporary.remove(target) else temporary[target] = percent
        } else {
            preferences.edit {
                if (percent == DEFAULT) remove(PREFIX + target.host) else putInt(PREFIX + target.host, percent)
            }
        }
        state.tabs.forEach { other ->
            val session = other.engineState.engineSession ?: return@forEach
            if (site(other) == target) applyZoom(session, percent)
        }
    }

    fun clear(state: BrowserState, domain: String? = null) {
        val root = domain?.trimEnd('.')?.lowercase()
        fun matches(host: String) = root == null || host == root || host.endsWith(".$root")
        preferences.edit {
            preferences.all.keys
                .filter { it.startsWith(PREFIX) && matches(it.removePrefix(PREFIX)) }
                .forEach { remove(it) }
        }
        if (domain == null) temporary.clear()
        state.tabs.forEach { tab ->
            val session = tab.engineState.engineSession ?: return@forEach
            val site = site(tab) ?: return@forEach
            if (domain == null || site.temporaryTab == null && matches(site.host)) applyZoom(session, DEFAULT)
        }
    }

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        if (action is EngineAction.LinkEngineSessionAction) {
            store.state.findTab(action.tabId)?.let { applyZoom(action.engineSession, percent(it) ?: DEFAULT) }
        }
        next(action)
        when (action) {
            is ContentAction.UpdateUrlAction -> store.state.findTab(action.sessionId)?.let(::applyToTab)
            is TabListAction.AddTabAction -> store.state.findTab(action.tab.id)?.let(::applyToTab)
            is TabListAction.AddMultipleTabsAction -> action.tabs.forEach(::applyToTab)
            is TabListAction.RemoveTabAction,
            is TabListAction.RemoveTabsAction,
            is TabListAction.RemoveAllTabsAction,
            TabListAction.RemoveAllPrivateTabsAction,
            TabListAction.RemoveAllNormalTabsAction ->
                if (temporary.isNotEmpty()) {
                    val openTabs = store.state.tabs.mapTo(hashSetOf()) { it.id }
                    temporary.keys.removeAll { it.temporaryTab !in openTabs }
                }
            else -> Unit
        }
    }

    private fun applyToTab(tab: TabSessionState) {
        tab.engineState.engineSession?.let { applyZoom(it, percent(tab) ?: DEFAULT) }
    }

    companion object {
        const val DEFAULT = 100
        val LEVELS = listOf(50, 55, 70, 85, DEFAULT, 115, 130, 145, 160, 175, 190, 200)
        private const val PREFIX = "dejavu_page_zoom:"
    }
}
