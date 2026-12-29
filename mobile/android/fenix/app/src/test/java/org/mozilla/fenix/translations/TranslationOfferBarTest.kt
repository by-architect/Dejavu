/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import android.net.ConnectivityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TranslationsBrowserState
import mozilla.components.browser.state.state.TranslationsState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.compose.base.theme.Theme
import mozilla.components.concept.engine.translate.DetectedLanguages
import mozilla.components.concept.engine.translate.Language
import mozilla.components.concept.engine.translate.TranslationDownloadSize
import mozilla.components.concept.engine.translate.TranslationEngineState
import mozilla.components.concept.engine.translate.TranslationSupport
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.TranslationOffer
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.theme.FirefoxTheme
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class TranslationOfferBarTest {
    @get:Rule val compose = createComposeRule()

    private val actions = mutableListOf<String>()
    private val french = Language("fr", "French")
    private val english = Language("en", "English")
    private val ready =
        TranslationsDialogState(
            initialFrom = french,
            initialTo = english,
            positiveButtonType = PositiveButtonType.Enabled,
        )

    private fun show(state: TranslationsDialogState) {
        compose.setContent {
            FirefoxTheme(theme = Theme.Light) {
                Box(Modifier.width(320.dp)) {
                    TranslationOfferBar(
                        state = state,
                        onTranslate = { actions.add("translate") },
                        onExpand = { actions.add("expand") },
                        onClose = { actions.add("close") },
                    )
                }
            }
        }
    }

    @Test
    fun `the language pair, translate and dismiss fit in one row and act independently`() {
        show(ready)
        val translate =
            compose.onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_positive_button))
        val close =
            compose.onNodeWithContentDescription(
                testContext.getString(R.string.translation_option_bottom_sheet_close_content_description)
            )
        val expand = compose.onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_title))
        assertEquals(
            testContext.getString(R.string.translation_toolbar_expand_action),
            expand.fetchSemanticsNode().config[SemanticsActions.OnClick].label,
        )
        compose.onNodeWithText("French").assertIsDisplayed()
        compose.onNodeWithText("English").assertIsDisplayed()
        compose
            .onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_translate_from))
            .assertDoesNotExist()
        val center = translate.fetchSemanticsNode().boundsInRoot.center.y
        assertEquals(center, close.fetchSemanticsNode().boundsInRoot.center.y, 1f)
        assertEquals(center, expand.fetchSemanticsNode().boundsInRoot.center.y, 1f)
        close.assertIsDisplayed().performClick()
        expand.assertIsDisplayed().performClick()
        translate.assertIsDisplayed().performClick()
        assertEquals(listOf("close", "expand", "translate"), actions)
    }

    private fun showPage(): BrowserStore {
        val languages =
            DetectedLanguages(documentLangTag = "fr", supportedDocumentLang = true, userPreferredLangTag = "en")
        val tab =
            createTab("https://example.org/")
                .copy(
                    translationsState =
                        TranslationsState(
                            isExpectedTranslate = true,
                            translationEngineState = TranslationEngineState(detectedLanguages = languages),
                            translationDownloadSize = TranslationDownloadSize(french, english, size = 1000L),
                        )
                )
        val engine =
            TranslationsBrowserState(
                isEngineSupported = true,
                supportedLanguages = TranslationSupport(listOf(french), listOf(english)),
            )
        val browser = BrowserStore(BrowserState(tabs = listOf(tab), selectedTabId = tab.id, translationEngine = engine))
        val components = testContext.components
        every { components.core.store } returns browser
        compose.setContent {
            FirefoxTheme(theme = Theme.Light) {
                TranslationOfferBar(
                    page = TranslationOffer(tab.id, tab.content.url),
                    browserStore = browser,
                    settings = components.settings,
                    onExpand = { error("Unexpected dialog") },
                    onClose = { error("Unexpected dismissal") },
                )
            }
        }
        compose.onNodeWithText("French").assertIsDisplayed()
        compose.onNodeWithText("English").assertIsDisplayed()
        return browser
    }

    @Test
    fun `accepting the offer starts translation on the offered page without opening the dialog`() {
        val browser = showPage()
        compose.onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_positive_button)).performClick()
        compose.waitUntil { browser.state.selectedTab?.translationsState?.isTranslateProcessing == true }
    }

    @Test
    fun `with Data Saver on and no wifi the download requires confirmation and can be cancelled`() {
        val manager = testContext.getSystemService(ConnectivityManager::class.java)!!
        shadowOf(manager).setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
        val components = testContext.components
        val wifi = components.wifiConnectionMonitor
        every { wifi.addOnWifiConnectedChangedListener(any()) } answers { firstArg<(Boolean) -> Unit>()(false) }
        every { components.settings.ignoreTranslationsDataSaverWarning } returns false
        every { components.core.fileSizeFormatter.formatSizeInBytes(1000L) } returns "1 KB"
        val browser = showPage()
        val translate =
            compose.onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_positive_button))
        translate.performClick()
        compose
            .onNodeWithText(testContext.getString(R.string.download_language_file_dialog_negative_button_text))
            .performClick()
        assertEquals(false, browser.state.selectedTab?.translationsState?.isTranslateProcessing)
        translate.assertIsDisplayed().performClick()
        compose
            .onNodeWithText(
                testContext.getString(R.string.download_language_file_dialog_positive_button_text_all_languages)
            )
            .performClick()
        compose.waitUntil { browser.state.selectedTab?.translationsState?.isTranslateProcessing == true }
    }

    @Test
    fun `translate opens the full controls if a language still needs to be chosen`() {
        show(TranslationsDialogState())
        compose.onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_positive_button)).performClick()
        assertEquals(listOf("expand"), actions)
    }

    @Test
    fun `a pending translation replaces the button with progress and can be dismissed`() {
        show(ready.copy(isTranslationInProgress = true))
        compose
            .onNodeWithText(testContext.getString(R.string.translations_bottom_sheet_positive_button))
            .assertDoesNotExist()
        compose
            .onNodeWithContentDescription(
                testContext.getString(R.string.translations_bottom_sheet_translating_in_progress_content_description)
            )
            .assertIsDisplayed()
        compose
            .onNodeWithContentDescription(
                testContext.getString(R.string.translation_option_bottom_sheet_close_content_description)
            )
            .performClick()
        assertEquals(listOf("close"), actions)
    }
}
