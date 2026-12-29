/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.browser

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.lib.state.ext.observeAsComposableState
import mozilla.components.lib.state.helpers.AbstractBinding
import mozilla.components.support.utils.KeyboardState
import mozilla.components.support.utils.keyboardAsState
import org.mozilla.fenix.R
import org.mozilla.fenix.browser.store.BrowserScreenState
import org.mozilla.fenix.browser.store.BrowserScreenStore
import org.mozilla.fenix.databinding.FragmentBrowserBinding
import org.mozilla.fenix.dejavu.browser.TranslationOffer
import org.mozilla.fenix.dejavu.browser.currentBarsLayout
import org.mozilla.fenix.dejavu.browser.navigationBarRoomPadding
import org.mozilla.fenix.theme.FirefoxTheme
import org.mozilla.fenix.translations.TranslationOfferBar
import org.mozilla.fenix.translations.TranslationToolbar
import org.mozilla.fenix.utils.Settings

/**
 * Helper for showing the translations banner.
 *
 * @param settings [Settings] used to access user settings.
 * @param browserStore [BrowserStore] to sync browser state changes from.
 * @param browserScreenStore [BrowserScreenStore] to sync the current translations status from.
 * @param binding [FragmentBrowserBinding] to inflate the banner into when needed.
 * @param onExpand invoked when user wants to expand the translations controls.
 * @param mainDispatcher The [CoroutineDispatcher] on which the state observation and updates will occur. Defaults to
 *   [Dispatchers.Main].
 */
class TranslationsBannerIntegration(
    private val settings: Settings,
    private val browserStore: BrowserStore,
    private val browserScreenStore: BrowserScreenStore,
    private val binding: FragmentBrowserBinding,
    private val onExpand: () -> Unit = {},
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : AbstractBinding<BrowserScreenState>(browserScreenStore, mainDispatcher) {

    private var browserFlowScope: CoroutineScope? = null
    private val offer = MutableStateFlow<TranslationOffer?>(null)

    private val translationsBanner: ComposeView?
        get() = (binding.root.findViewById<View>(R.id.translationsBanner) as? ComposeView)

    override fun stop() {
        super.stop()
        closeBrowserFlowScope()
    }

    /** Show a translation offer only while its page is selected. */
    fun offerTranslation(tab: TabSessionState) {
        offer.value = TranslationOffer(tab.id, tab.content.url)
    }

    /** Clear the offer when the user opens the full translation controls from any entry point. */
    fun dismissOffer() {
        offer.value = null
    }

    override suspend fun onState(flow: Flow<BrowserScreenState>) {
        flow
            .map { it.pageTranslationStatus.isTranslated }
            .distinctUntilChanged()
            .combine(offer, ::Pair)
            .collect { (translated, page) ->
                closeBrowserFlowScope()
                if (!translated && page == null) {
                    // Ensure we're not inflating the stub just to hide it.
                    dismissBanner()
                    return@collect
                }
                val banner = getViewOrInflate()
                banner.behavior =
                    TranslationsBannerBehavior(
                        context = banner.context,
                        isAddressBarAtBottom = settings.shouldUseBottomToolbar,
                        isNavBarShown = settings.shouldUseExpandedToolbar,
                    )
                banner.setContent { TranslationsBannerHost(page) }
                observePage(page)
            }
    }

    private fun observePage(page: TranslationOffer?) {
        browserFlowScope =
            browserStore.flowScoped(dispatcher = mainDispatcher) { flow ->
                flow
                    .onEach { state ->
                        if (page != null && !page.isCurrent(state)) {
                            offer.compareAndSet(page, null)
                        }
                    }
                    .map { state ->
                        val tab = state.selectedTab
                        tab?.mediaSessionState?.fullscreen == true || tab?.content?.fullScreen == true
                    }
                    .distinctUntilChanged()
                    .collect { isInFullScreen ->
                        translationsBanner?.apply {
                            isVisible = !isInFullScreen
                            if (!isInFullScreen) {
                                (behavior as TranslationsBannerBehavior).forceExpand(this)
                            }
                        }
                    }
            }
    }

    private fun closeBrowserFlowScope() {
        browserFlowScope?.cancel()
        browserFlowScope = null
    }

    private fun dismissBanner() {
        translationsBanner?.apply {
            isVisible = false
            behavior = null
            disposeComposition()
        }
    }

    @Composable
    private fun TranslationsBannerHost(page: TranslationOffer?) {
        val keyboardState by keyboardAsState()
        if (keyboardState == KeyboardState.Opened) return

        FirefoxTheme {
            val padding = if (currentBarsLayout().hasBarBelowPages) Modifier else Modifier.navigationBarRoomPadding()
            Box(modifier = padding) {
                if (page != null) {
                    TranslationOfferBar(
                        page = page,
                        browserStore = browserStore,
                        settings = settings,
                        onExpand = onExpand,
                        onClose = ::dismissOffer,
                    )
                } else {
                    val status by browserScreenStore.observeAsComposableState { it.pageTranslationStatus }
                    TranslationToolbar(
                        label =
                            stringResource(
                                R.string.translation_toolbar_translated_from_and_to,
                                status.fromSelectedLanguage?.localizedDisplayName.orEmpty(),
                                status.toSelectedLanguage?.localizedDisplayName.orEmpty(),
                            ),
                        onExpand = onExpand,
                        onClose = {
                            closeBrowserFlowScope()
                            dismissBanner()
                        },
                    )
                }
            }
        }
    }

    private fun getViewOrInflate(): ComposeView =
        translationsBanner
            ?: (binding.translationsBannerStub.inflate() as ComposeView).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            }

    private var View.behavior: CoordinatorLayout.Behavior<View>?
        get() = (layoutParams as? CoordinatorLayout.LayoutParams)?.behavior
        set(value) {
            (layoutParams as? CoordinatorLayout.LayoutParams)?.behavior = value
        }
}
