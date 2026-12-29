/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import android.net.Uri
import java.util.Collections
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.TranslationsBrowserState

internal data class TranslationOffer(val tabId: String, val url: String) {
    fun isCurrent(state: BrowserState): Boolean {
        val tab = state.selectedTab ?: return false
        return tab.id == tabId && tab.content.url == url && tab.allowsTranslationOffer(state.translationEngine)
    }
}

private fun TabSessionState.allowsTranslationOffer(engine: TranslationsBrowserState): Boolean {
    if (engine.isEngineSupported != true || !engine.isTranslationsEnabled || engine.offerTranslation == false) {
        return false
    }
    if (readerState.active || translationsState.isTranslated || translationsState.translationError != null) return false
    val settings = translationsState.pageSettings ?: return true
    return settings.alwaysOfferPopup != false &&
        settings.neverTranslateSite != true &&
        settings.neverTranslateLanguage != true &&
        settings.alwaysTranslateLanguage != true
}

/**
 * Offers to translate a site in a language the user does not read, once for each site while Dejavu runs. Firefox only
 * offers it the first time ever a site is visited, so later visits never asked again (#279). The user's choices still
 * count: no offer when offering is turned off, or for a site or language they never want translated, or one translated
 * by itself.
 */
object TranslationOffers {
    /** What to do for the shown tab. */
    enum class Step { NONE, FETCH_SETTINGS, OFFER }

    private val offeredSites: MutableSet<String> = Collections.synchronizedSet(HashSet())

    // Sites whose translation settings were asked for, once, so a failing fetch is not asked for again and again.
    private val askedSites: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** What to do for [tab], given the browser's translations state [engine]. */
    fun stepFor(tab: TabSessionState, engine: TranslationsBrowserState): Step {
        val translations = tab.translationsState
        val site = siteOf(tab) ?: return Step.NONE
        if (!translations.isExpectedTranslate || translations.isTranslateProcessing || site in offeredSites) {
            return Step.NONE
        }
        if (!tab.allowsTranslationOffer(engine)) return Step.NONE
        if (translations.pageSettings == null) {
            return if (askedSites.add(site)) Step.FETCH_SETTINGS else Step.NONE
        }
        return if (offeredSites.add(site)) Step.OFFER else Step.NONE
    }

    /** Whether Firefox's offer for [tab] is the first one for its site. */
    fun acceptEngineOffer(tab: TabSessionState, engine: TranslationsBrowserState): Boolean =
        !tab.translationsState.isTranslateProcessing &&
            tab.allowsTranslationOffer(engine) &&
            (siteOf(tab)?.let(offeredSites::add) ?: true)

    private fun siteOf(tab: TabSessionState): String? = runCatching { Uri.parse(tab.content.url).host }.getOrNull()
}
