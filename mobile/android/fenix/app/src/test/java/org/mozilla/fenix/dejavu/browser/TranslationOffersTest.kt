/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.ReaderState
import mozilla.components.browser.state.state.TranslationsBrowserState
import mozilla.components.browser.state.state.TranslationsState
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.engine.translate.TranslationPageSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranslationOffersTest {
    private val engine = TranslationsBrowserState(isEngineSupported = true, offerTranslation = true)
    private val translations = TranslationsState(isExpectedTranslate = true, pageSettings = TranslationPageSettings())
    private val tab = createTab("https://offer.example/article").copy(translationsState = translations)
    private val state = BrowserState(tabs = listOf(tab), selectedTabId = tab.id, translationEngine = engine)
    private val offer = TranslationOffer(tab.id, tab.content.url)

    @Test
    fun `another tab or a new page cannot accept the old offer`() {
        val other = createTab(tab.content.url).copy(translationsState = translations)
        val next = tab.copy(content = tab.content.copy(url = "https://offer.example/next"))
        assertTrue(offer.isCurrent(state))
        assertFalse(offer.isCurrent(state.copy(tabs = listOf(tab, other), selectedTabId = other.id)))
        assertFalse(offer.isCurrent(state.copy(tabs = listOf(next))))
        assertFalse(offer.isCurrent(BrowserState()))
    }

    @Test
    fun `translation completion, reader mode and exclusions retire a visible offer`() {
        val excluded = TranslationPageSettings(neverTranslateSite = true)
        val reader = tab.copy(readerState = ReaderState(active = true))
        val translated = tab.copy(translationsState = translations.copy(isTranslated = true))
        val blocked = tab.copy(translationsState = translations.copy(pageSettings = excluded))
        assertFalse(offer.isCurrent(state.copy(tabs = listOf(reader))))
        assertFalse(offer.isCurrent(state.copy(tabs = listOf(translated))))
        assertFalse(offer.isCurrent(state.copy(tabs = listOf(blocked))))
        assertFalse(offer.isCurrent(state.copy(translationEngine = engine.copy(offerTranslation = false))))
        assertFalse(offer.isCurrent(state.copy(translationEngine = engine.copy(isTranslationsEnabled = false))))
    }

    @Test
    fun `a late engine offer does not reopen a dismissed site offer`() {
        assertEquals(TranslationOffers.Step.OFFER, TranslationOffers.stepFor(tab, engine))
        assertFalse(TranslationOffers.acceptEngineOffer(tab, engine))
        assertEquals(TranslationOffers.Step.NONE, TranslationOffers.stepFor(tab, engine))
    }
}
