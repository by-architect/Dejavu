/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject
import org.mozilla.fenix.dejavu.settings.DejavuSettings

/**
 * Per-site exceptions to Pure black. Private overrides last only until the last private tab closes.
 */
internal class AmoledPages(private val settings: DejavuSettings) {
    private var disabled by mutableStateOf(settings.amoledDisabledHosts)
    private val privateOverrides = mutableStateMapOf<String, Boolean>()
    private val pages = mutableStateMapOf<EngineSession, Page>()
    private var oled by mutableStateOf(false)

    fun install(engine: Engine, store: BrowserStore, useOled: Boolean) {
        setTheme(useOled)
        engine.installBuiltInWebExtension(
            id = "amoled@dejavu",
            url = "resource://android/assets/extensions/dejavu-amoled/",
            onSuccess = { extension ->
                store.flowScoped(dispatcher = Dispatchers.Main) { flow ->
                    flow
                        .distinctUntilChanged { old, new ->
                            sameSessions(old.tabs, new.tabs) &&
                                sameSessions(old.customTabs, new.customTabs)
                        }
                        .collect { state ->
                            val sessions = state.tabs + state.customTabs
                            forgetClosedTabs(sessions)
                            for (tab in sessions) {
                                val session = tab.engineState.engineSession ?: continue
                                if (!extension.hasContentMessageHandler(session, PORT_NAME)) {
                                    val messages = handler(tab.content.private)
                                    extension.registerContentMessageHandler(
                                        session,
                                        PORT_NAME,
                                        messages,
                                    )
                                }
                            }
                        }
                }
            },
            onError = { Logger("AmoledPages").error("Could not install AMOLED pages", it) },
        )
    }

    private fun sameSessions(old: List<SessionState>, new: List<SessionState>) =
        old === new ||
            old.size == new.size &&
                old.indices.all {
                    old[it].engineState.engineSession === new[it].engineState.engineSession &&
                        old[it].content.private == new[it].content.private
                }

    internal fun forgetClosedTabs(sessions: List<SessionState>) {
        if (pages.isNotEmpty()) {
            pages.keys.retainAll(sessions.mapNotNull { it.engineState.engineSession }.toSet())
        }
        if (sessions.none { it.content.private }) privateOverrides.clear()
    }

    fun setTheme(useOled: Boolean) {
        if (oled == useOled) return
        oled = useOled
        pages.values.forEach { it.update() }
    }

    /** A missing connection means the page cannot be recolored, even if the theme is selected. */
    fun enabledFor(tab: TabSessionState): Boolean? = pageFor(tab)?.enabled()

    fun toggle(tab: TabSessionState) {
        val page = pageFor(tab) ?: return
        val enable = !page.enabled()
        if (page.private) {
            privateOverrides[page.host] = enable
        } else {
            disabled = if (enable) disabled - page.host else disabled + page.host
            settings.amoledDisabledHosts = disabled
        }
        pages.values
            .filter { it.host == page.host && (!page.private || it.private) }
            .forEach { it.update() }
    }

    private fun pageFor(tab: TabSessionState): Page? {
        if (!oled || tab.readerState.active || tab.content.isPdf) return null
        val session = tab.engineState.engineSession ?: return null
        return pages[session]?.takeIf {
            it.private == tab.content.private && it.host == hostOf(tab.content.url)
        }
    }

    internal fun handler(private: Boolean) =
        object : MessageHandler {
            override fun onPortConnected(port: Port) {
                val session = port.engineSession ?: return
                val host = hostOf(port.senderUrl()) ?: return
                val page = Page(port, host, private)
                pages[session] = page
                page.update()
            }

            override fun onPortDisconnected(port: Port) {
                val session = port.engineSession ?: return
                if (pages[session]?.port === port) pages.remove(session)
            }
        }

    private inner class Page(val port: Port, val host: String, val private: Boolean) {
        fun enabled(): Boolean {
            val privateChoice = if (private) privateOverrides[host] else null
            return oled && (privateChoice ?: (host !in disabled))
        }

        fun update() = port.postMessage(JSONObject().put("enabled", enabled()))
    }

    private fun hostOf(url: String): String? =
        try {
            val uri = URI(url)
            uri.host?.lowercase()?.removePrefix("www.")?.takeIf {
                uri.scheme == "http" || uri.scheme == "https"
            }
        } catch (_: URISyntaxException) {
            null
        }

    private companion object {
        const val PORT_NAME = "dejavuAmoled"
    }
}
