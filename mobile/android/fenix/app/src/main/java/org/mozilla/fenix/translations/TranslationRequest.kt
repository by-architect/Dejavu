/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import mozilla.components.concept.engine.translate.TranslationError
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.translations.preferences.downloadlanguages.DownloadLanguageFileDialog
import org.mozilla.fenix.translations.preferences.downloadlanguages.DownloadLanguageFileDialogType
import org.mozilla.fenix.translations.preferences.downloadlanguages.DownloadLanguagesFeature

/** The offer bar and the full dialog share the same language selection and Data Saver confirmation. */
@Composable
internal fun rememberTranslationRequest(
    store: TranslationsDialogStore,
    sessionId: String?,
    isCurrent: () -> Boolean = { true },
    onCancelDownload: () -> Unit = {},
): () -> Unit {
    val context = LocalContext.current
    val components = context.components
    val settings = components.settings
    var usingDataSaver by remember(store) { mutableStateOf(false) }
    var downloadSize by remember(store) { mutableStateOf<Long?>(null) }

    LifecycleStartEffect(store) {
        val binding =
            TranslationsDialogBinding(
                browserStore = components.core.store,
                sessionId = sessionId,
                translationsDialogStore = store,
                getTranslatedPageTitle = { from, to ->
                    context.getString(R.string.translations_bottom_sheet_title_translation_completed, from, to)
                },
            )
        val downloads = DownloadLanguagesFeature(context, components.wifiConnectionMonitor) { usingDataSaver = it }
        binding.start()
        downloads.start()
        store.dispatch(TranslationsDialogAction.InitTranslationsDialog)
        onStopOrDispose {
            binding.stop()
            downloads.stop()
        }
    }

    downloadSize?.let { size ->
        var ignoreWarning by remember { mutableStateOf(false) }
        DownloadLanguageFileDialog(
            downloadLanguageDialogType = DownloadLanguageFileDialogType.TranslationRequest,
            fileSizeFormatter = components.core.fileSizeFormatter,
            fileSize = size,
            isCheckBoxEnabled = ignoreWarning,
            onSavingModeStateChange = { ignoreWarning = it },
            onConfirmDownload = {
                downloadSize = null
                if (isCurrent()) {
                    settings.ignoreTranslationsDataSaverWarning = ignoreWarning
                    store.dispatch(TranslationsDialogAction.TranslateAction)
                }
            },
            onCancel = {
                downloadSize = null
                onCancelDownload()
            },
        )
    }

    return {
        val state = store.state
        val size = state.translationDownloadSize?.size
        when {
            !isCurrent() || state.isTranslationInProgress -> Unit
            state.error is TranslationError.CouldNotLoadLanguagesError ->
                store.dispatch(TranslationsDialogAction.FetchSupportedLanguages)
            usingDataSaver && !settings.ignoreTranslationsDataSaverWarning && size != null -> downloadSize = size
            else -> store.dispatch(TranslationsDialogAction.TranslateAction)
        }
    }
}
