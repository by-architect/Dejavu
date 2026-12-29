/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.browser

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.mapNotNull
import mozilla.components.browser.state.action.TranslationsAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.TranslationsState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.translate.TranslationOperation
import mozilla.components.concept.engine.translate.initialFromLanguage
import mozilla.components.concept.engine.translate.initialToLanguage
import mozilla.components.lib.state.helpers.AbstractBinding
import org.mozilla.fenix.GleanMetrics.Translations
import org.mozilla.fenix.browser.store.BrowserScreenAction.PageTranslationStatusUpdated
import org.mozilla.fenix.browser.store.BrowserScreenStore
import org.mozilla.fenix.components.AppStore
import org.mozilla.fenix.components.appstate.AppAction.SnackbarAction
import org.mozilla.fenix.components.appstate.snackbar.SnackbarState
import org.mozilla.fenix.dejavu.browser.TranslationOffers
import org.mozilla.fenix.translations.TranslationsDialogFragment
import org.mozilla.fenix.translations.TranslationsFlowState

/**
 * A binding for observing [TranslationsState] changes from the [BrowserStore] and updating the translations action
 * button.
 *
 * @param browserStore [BrowserStore] observed for any changes related to [TranslationsState].
 * @param browserScreenStore [BrowserScreenStore] integrating all browsing features.
 * @param appStore [AppStore] integrating all application wide features.
 * @param onTranslationStatusUpdate Invoked when the translation status of the current page is updated.
 * @param onOfferTranslation Shows the translation bar for the given page.
 * @param onShowTranslationsDialog Opens [TranslationsDialogFragment] to handle translation errors.
 * @param mainDispatcher The [CoroutineDispatcher] on which the state observation and updates will occur. Defaults to
 *   [Dispatchers.Main].
 */
class TranslationsBinding(
    private val browserStore: BrowserStore,
    private val browserScreenStore: BrowserScreenStore? = null,
    private val appStore: AppStore? = null,
    private val onTranslationStatusUpdate: (PageTranslationStatus) -> Unit = { _ -> },
    private val onOfferTranslation: (TabSessionState) -> Unit = {},
    private val onShowTranslationsDialog: () -> Unit = {},
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : AbstractBinding<BrowserState>(browserStore, mainDispatcher) {

    @Suppress("LongMethod", "CognitiveComplexMethod")
    override suspend fun onState(flow: Flow<BrowserState>) {
        // Browser level flows
        val browserFlow =
            flow
                .mapNotNull { state -> state }
                .distinctUntilChangedBy {
                    it.translationEngine
                }

        // Session level flows
        val sessionFlow =
            flow
                .mapNotNull { state -> state.selectedTab }
                .distinctUntilChangedBy {
                    Triple(it.id, it.translationsState, it.readerState)
                }

        // Applying the flows together
        sessionFlow
            .combine(browserFlow) { sessionState, browserState ->
                TranslationsFlowState(
                    sessionState,
                    browserState,
                )
            }
            .collect { state ->
                // Browser Translations State Behavior (Global)
                val browserTranslationsState = state.browserState.translationEngine
                val translateFromLanguages = browserTranslationsState.supportedLanguages?.fromLanguages
                val translateToLanguages = browserTranslationsState.supportedLanguages?.toLanguages
                val isEngineSupported = browserTranslationsState.isEngineSupported
                val isTranslationsEnabled = browserTranslationsState.isTranslationsEnabled
                val isTranslationsActive = isEngineSupported == true && isTranslationsEnabled

                // Session Translations State Behavior (Tab)
                val sessionTranslationsState = state.sessionState.translationsState

                if (state.sessionState.readerState.active) {
                    onTranslationStateUpdated(
                        PageTranslationStatus(
                            isTranslationPossible = false,
                            isTranslated = false,
                            isTranslateProcessing = false,
                        )
                    )
                    // The already translated case
                } else if (isTranslationsActive && sessionTranslationsState.isTranslated) {
                    val fromSelected =
                        sessionTranslationsState.translationEngineState?.initialFromLanguage(translateFromLanguages)
                    val toSelected =
                        sessionTranslationsState.translationEngineState?.initialToLanguage(translateToLanguages)

                    if (fromSelected != null && toSelected != null) {
                        onTranslationStateUpdated(
                            PageTranslationStatus(
                                isTranslationPossible = true,
                                isTranslated = true,
                                isTranslateProcessing = sessionTranslationsState.isTranslateProcessing,
                                fromSelectedLanguage = fromSelected,
                                toSelectedLanguage = toSelected,
                            )
                        )
                    }
                    // A translation is processing or expected to process
                } else if (isTranslationsActive && sessionTranslationsState.isExpectedTranslate) {
                    onTranslationStateUpdated(
                        PageTranslationStatus(
                            isTranslationPossible = true,
                            isTranslated = false,
                            isTranslateProcessing = sessionTranslationsState.isTranslateProcessing,
                        )
                    )
                } else {
                    onTranslationStateUpdated(
                        PageTranslationStatus(
                            isTranslationPossible = false,
                            isTranslated = false,
                            isTranslateProcessing = false,
                        )
                    )
                }
                // A translation offer is expected
                if (isTranslationsActive && sessionTranslationsState.isOfferTranslate) {
                    browserStore.dispatch(
                        TranslationsAction.TranslateOfferAction(
                            tabId = state.sessionState.id,
                            isOfferTranslate = false,
                        )
                    )
                    if (TranslationOffers.acceptEngineOffer(state.sessionState, browserTranslationsState)) {
                        offerToTranslateCurrentPage(state.sessionState)
                    }
                } else if (isTranslationsActive && !state.sessionState.readerState.active) {
                    // Dejavu: offers to translate every site that can be, once while Dejavu runs, see TranslationOffers.
                    when (TranslationOffers.stepFor(state.sessionState, browserTranslationsState)) {
                        TranslationOffers.Step.FETCH_SETTINGS -> browserStore.dispatch(
                            TranslationsAction.OperationRequestedAction(
                                tabId = state.sessionState.id,
                                operation = TranslationOperation.FETCH_PAGE_SETTINGS,
                            ),
                        )
                        TranslationOffers.Step.OFFER -> offerToTranslateCurrentPage(state.sessionState)
                        TranslationOffers.Step.NONE -> Unit
                    }
                }

                // Trigger automatic popup to show errors
                if (
                    isTranslationsActive &&
                        sessionTranslationsState.isExpectedTranslate &&
                        sessionTranslationsState.translationError != null
                ) {
                    onShowTranslationsDialog()
                }
            }
    }

    private fun onTranslationStateUpdated(state: PageTranslationStatus) {
        val snackbarState = appStore?.state?.snackbarState
        val previousSnackbar =
            (snackbarState as? SnackbarState.None)?.previous ?: (snackbarState as? SnackbarState.Dismiss)?.previous

        if (previousSnackbar is SnackbarState.TranslationInProgress) {
            appStore?.dispatch(SnackbarAction.SnackbarDismissed)
        }

        onTranslationStatusUpdate(state)
        browserScreenStore?.dispatch(PageTranslationStatusUpdated(state))
    }

    private fun offerToTranslateCurrentPage(tab: TabSessionState) {
        recordTranslationStartTelemetry()
        appStore?.dispatch(SnackbarAction.SnackbarDismissed)
        onOfferTranslation(tab)
    }

    @VisibleForTesting
    internal fun recordTranslationStartTelemetry() {
        Translations.action.record(Translations.ActionExtra("main_flow_toolbar"))
    }
}
