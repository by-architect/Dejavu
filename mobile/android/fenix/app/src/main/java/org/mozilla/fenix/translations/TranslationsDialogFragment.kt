/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import android.content.DialogInterface
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.DialogFragment
import androidx.fragment.compose.content
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import mozilla.components.browser.state.selector.findCustomTab
import mozilla.components.browser.state.selector.findTabOrCustomTabOrSelectedTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.translate.Language
import mozilla.components.lib.state.ext.observeAsComposableState
import org.mozilla.fenix.GleanMetrics.Translations
import org.mozilla.fenix.R
import org.mozilla.fenix.components.AppStore
import org.mozilla.fenix.components.appstate.AppAction
import org.mozilla.fenix.dejavu.browser.shownPopupTheme
import org.mozilla.fenix.dejavu.ui.LocalPopupTheme
import org.mozilla.fenix.ext.openToBrowser
import org.mozilla.fenix.ext.requireComponents
import org.mozilla.fenix.nimbus.FxNimbus
import org.mozilla.fenix.settings.SupportUtils
import org.mozilla.fenix.theme.FirefoxTheme

/** The page to show when the translation dialog opens. */
enum class TranslationsDialogAccessPoint {
    Translations,
    TranslationsOptions,
}

/** Shows translation controls and options for the requested tab. */
class TranslationsDialogFragment : DialogFragment() {

    private val args by navArgs<TranslationsDialogFragmentArgs>()

    private val appStore: AppStore by lazy { requireComponents.appStore }
    private val browserStore: BrowserStore by lazy { requireComponents.core.store }

    private lateinit var translationsDialogStore: TranslationsDialogStore

    private var isTranslationInProgress: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, 0)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    @Suppress("LongMethod", "CognitiveComplexMethod")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        translationsDialogStore =
            TranslationsDialogStore(
                TranslationsDialogState(),
                listOf(
                    TranslationsDialogMiddleware(
                        browserStore = browserStore,
                        settings = requireComponents.settings,
                        sessionId = args.sessionId,
                    )
                ),
            )
        return content {
            FirefoxTheme {
                var showTranslation by rememberSaveable {
                    mutableStateOf(args.translationsDialogAccessPoint == TranslationsDialogAccessPoint.Translations)
                }
                BackHandler(enabled = !showTranslation) { showTranslation = true }

                val translationsDialogState = translationsDialogStore.observeAsComposableState { it }.value

                val learnMoreUrl =
                    SupportUtils.getSumoURLForTopic(
                        requireContext(),
                        SupportUtils.SumoTopic.TRANSLATIONS,
                    )

                isTranslationInProgress = translationsDialogState.isTranslationInProgress

                if (translationsDialogState.dismissDialogState is DismissDialogState.Dismiss) {
                    LaunchedEffect(Unit) { dismissDialog() }
                }

                CompositionLocalProvider(LocalPopupTheme provides shownPopupTheme(args.sessionId)) {
                    val translate =
                        rememberTranslationRequest(translationsDialogStore, args.sessionId) {
                            if (!showTranslation) {
                                translationsDialogStore.dispatch(
                                    TranslationsDialogAction.UpdatePageSettingsValue(
                                        TranslationPageSettingsOption.AlwaysTranslateLanguage(),
                                        false,
                                    )
                                )
                            }
                        }
                    TranslationsAnimation(showMainPage = showTranslation) { showMainPage ->
                        if (showMainPage) {
                            TranslationsDialogContent(
                                learnMoreUrl = learnMoreUrl,
                                showPageSettings = FxNimbus.features.translations.value().pageSettingsEnabled,
                                translationsDialogState = translationsDialogState,
                                onSettingClicked = {
                                    Translations.action.record(Translations.ActionExtra("page_settings"))
                                    showTranslation = false
                                },
                                onTranslate = translate,
                            )
                        } else {
                            TranslationsOptionsDialogContent(
                                learnMoreUrl = learnMoreUrl,
                                showGlobalSettings = FxNimbus.features.translations.value().globalSettingsEnabled,
                                isTranslated = translationsDialogState.isTranslated,
                                initialFrom = translationsDialogState.initialFrom,
                                onBackClicked = { showTranslation = true },
                                onTranslate = translate,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TranslationsDialogContent(
        learnMoreUrl: String,
        showPageSettings: Boolean,
        translationsDialogState: TranslationsDialogState,
        onSettingClicked: () -> Unit,
        onTranslate: () -> Unit,
    ) {
        val localView = LocalView.current

        TranslationsDialog(
            translationsDialogState = translationsDialogState,
            learnMoreUrl = learnMoreUrl,
            showPageSettings = showPageSettings,
            showFirstTime = requireComponents.settings.showFirstTimeTranslation,
            onDismiss = ::dismiss,
            onSettingClicked = onSettingClicked,
            onLearnMoreClicked = { openBrowserAndLoad(learnMoreUrl) },
            onPositiveButtonClicked = onTranslate,
            onNegativeButtonClicked = {
                if (translationsDialogState.isTranslated || translationsDialogState.isTranslationInProgress) {
                    @Suppress("DEPRECATION")
                    localView.announceForAccessibility(
                        requireContext()
                            .getString(R.string.translations_bottom_sheet_restore_accessibility_announcement)
                    )
                    isTranslationInProgress = false
                    translationsDialogStore.dispatch(TranslationsDialogAction.RestoreTranslation)
                }
                dismiss()
            },
            onFromSelected = { fromLanguage ->
                translationsDialogState.initialTo?.let {
                    translationsDialogStore.dispatch(
                        TranslationsDialogAction.FetchDownloadFileSizeAction(
                            toLanguage = it,
                            fromLanguage = fromLanguage,
                        )
                    )
                }

                translationsDialogStore.dispatch(TranslationsDialogAction.UpdateFromSelectedLanguage(fromLanguage))
            },
            onToSelected = { toLanguage ->
                translationsDialogState.initialFrom?.let {
                    translationsDialogStore.dispatch(
                        TranslationsDialogAction.FetchDownloadFileSizeAction(
                            toLanguage = toLanguage,
                            fromLanguage = it,
                        )
                    )
                }

                translationsDialogStore.dispatch(TranslationsDialogAction.UpdateToSelectedLanguage(toLanguage))
            },
        )
    }

    @Composable
    private fun TranslationsOptionsDialogContent(
        learnMoreUrl: String,
        showGlobalSettings: Boolean,
        isTranslated: Boolean,
        initialFrom: Language? = null,
        onBackClicked: () -> Unit,
        onTranslate: () -> Unit,
    ) {
        val pageSettingsState =
            browserStore
                .observeAsComposableState { state ->
                    state.findTabOrCustomTabOrSelectedTab(args.sessionId)?.translationsState?.pageSettings
                }
                .value

        val offerTranslation =
            browserStore
                .observeAsComposableState { state ->
                    state.translationEngine.offerTranslation
                }
                .value

        val pageSettingsError =
            browserStore
                .observeAsComposableState { state ->
                    state.findTabOrCustomTabOrSelectedTab(args.sessionId)?.translationsState?.settingsError
                }
                .value

        val localView = LocalView.current

        TranslationOptionsDialog(
            translationPageSettings = pageSettingsState,
            translationPageSettingsError = pageSettingsError,
            offerTranslation = offerTranslation,
            showGlobalSettings = showGlobalSettings,
            initialFrom = initialFrom,
            onDismiss = ::dismiss,
            onStateChange = { type, checked ->
                if (type is TranslationPageSettingsOption.AlwaysTranslateLanguage && checked && !isTranslated) {
                    onTranslate()
                }
                translationsDialogStore.dispatch(
                    TranslationsDialogAction.UpdatePageSettingsValue(
                        type,
                        checked,
                    )
                )

                if (checked) {
                    @Suppress("DEPRECATION")
                    localView.announceForAccessibility(type.descriptionId?.let { getString(it) })
                }
            },
            onBackClicked = onBackClicked,
            onTranslationSettingsClicked = {
                Translations.action.record(Translations.ActionExtra("global_settings"))
                findNavController()
                    .navigate(
                        TranslationsDialogFragmentDirections
                            .actionTranslationsDialogFragmentToTranslationSettingsFragment()
                    )
            },
            aboutTranslationClicked = {
                openBrowserAndLoad(learnMoreUrl)
            },
        )
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)

        if (isTranslationInProgress == true) {
            appStore.dispatch(
                AppAction.TranslationsAction.TranslationStarted(
                    sessionId = browserStore.state.findTabOrCustomTabOrSelectedTab(args.sessionId)?.id
                )
            )
        }
    }

    private fun openBrowserAndLoad(learnMoreUrl: String) {
        val sessionId = args.sessionId
        when (sessionId != null && browserStore.state.findCustomTab(sessionId) != null) {
            true -> {
                requireComponents.useCases.sessionUseCases.loadUrl(
                    url = learnMoreUrl,
                    sessionId = sessionId,
                )
                dismiss()
                return
            }

            else -> {
                findNavController().openToBrowser()
                requireComponents.useCases.fenixBrowserUseCases.loadUrlOrSearch(
                    searchTermOrURL = learnMoreUrl,
                    newTab = true,
                )
            }
        }
    }

    private fun dismissDialog() {
        if (requireComponents.settings.showFirstTimeTranslation) {
            requireComponents.settings.showFirstTimeTranslation = false
        }
        dismiss()
    }
}
