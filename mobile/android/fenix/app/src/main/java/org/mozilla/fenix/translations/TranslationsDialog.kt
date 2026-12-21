/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import java.util.Locale
import mozilla.components.compose.base.LinkText
import mozilla.components.compose.base.LinkTextState
import mozilla.components.compose.base.theme.PreviewThemeProvider
import mozilla.components.compose.base.theme.Theme
import mozilla.components.concept.engine.translate.Language
import mozilla.components.concept.engine.translate.TranslationError
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.ui.DejavuButtonGap
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.DejavuDialogCard
import org.mozilla.fenix.dejavu.ui.DejavuDropdownMenu
import org.mozilla.fenix.dejavu.ui.DejavuMenuItem
import org.mozilla.fenix.dejavu.ui.DejavuPopup
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.theme.FirefoxTheme

@Suppress("LongParameterList")
@Composable
internal fun TranslationsDialog(
    translationsDialogState: TranslationsDialogState,
    learnMoreUrl: String,
    showPageSettings: Boolean,
    showFirstTime: Boolean,
    onDismiss: () -> Unit,
    onSettingClicked: () -> Unit,
    onLearnMoreClicked: () -> Unit,
    onPositiveButtonClicked: () -> Unit,
    onNegativeButtonClicked: () -> Unit,
    onFromSelected: (Language) -> Unit,
    onToSelected: (Language) -> Unit,
) {
    val state = translationsDialogState
    val title = when {
        state.isTranslated && state.translatedPageTitle != null -> state.translatedPageTitle
        showFirstTime ->
            stringResource(R.string.translations_bottom_sheet_title_first_time, stringResource(R.string.firefox))
        else -> stringResource(R.string.translations_bottom_sheet_title)
    }

    DejavuDialogCard(
        title = title,
        icon = iconsR.drawable.mozac_ic_translate_24,
        titleAction = { TranslationCloseButton(onDismiss) },
        buttons = {
            if (showPageSettings) {
                IconButton(onClick = onSettingClicked) {
                    Icon(
                        painter = iconPainter(R.drawable.dejavu_ic_settings_24),
                        contentDescription = stringResource(R.string.translation_option_bottom_sheet_title_heading),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                DejavuButtonGap()
            }
            TranslationButtons(state, onPositiveButtonClicked, onNegativeButtonClicked)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showFirstTime) {
                TranslationsDialogInfoMessage(learnMoreUrl, onLearnMoreClicked)
            }
            TranslationWarning(state)
            LanguageSelectors(state, onFromSelected, onToSelected)
        }
    }
}

@Composable
internal fun TranslationCloseButton(onDismiss: () -> Unit) {
    IconButton(onClick = onDismiss) {
        Icon(
            painter = iconPainter(iconsR.drawable.mozac_ic_cross_24),
            contentDescription = stringResource(R.string.translation_option_bottom_sheet_close_content_description),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TranslationButtons(state: TranslationsDialogState, onTranslate: () -> Unit, onCancel: () -> Unit) {
    val cancel = when {
        state.error is TranslationError.LanguageNotSupportedError -> R.string.translations_bottom_sheet_negative_button_error
        state.error == null && state.isTranslated -> R.string.translations_bottom_sheet_negative_button_restore
        else -> R.string.translations_bottom_sheet_negative_button
    }
    DejavuDialogButton(text = stringResource(cancel), onClick = onCancel)

    val retry = state.error is TranslationError.CouldNotLoadLanguagesError
    if (!retry && state.isTranslationInProgress) {
        DownloadIndicator(
            text = stringResource(R.string.translations_bottom_sheet_translating_in_progress),
            contentDescription = stringResource(R.string.translations_bottom_sheet_translating_in_progress_content_description),
            icon = iconPainter(iconsR.drawable.mozac_ic_sync_24),
        )
    } else {
        DejavuDialogButton(
            text = stringResource(
                if (retry) R.string.translations_bottom_sheet_positive_button_error
                else R.string.translations_bottom_sheet_positive_button,
            ),
            onClick = onTranslate,
            enabled = retry || state.positiveButtonType == PositiveButtonType.Enabled,
            style = DejavuButtonStyle.Primary,
        )
    }
}

@Composable
private fun LanguageSelectors(
    state: TranslationsDialogState,
    onFromSelected: (Language) -> Unit,
    onToSelected: (Language) -> Unit,
) {
    if (state.error is TranslationError.CouldNotLoadLanguagesError) return
    val unsupported = state.error is TranslationError.LanguageNotSupportedError
    val from = state.fromLanguages?.takeUnless { state.error == null && state.isTranslated }
    val to = state.toLanguages?.takeUnless { unsupported }
    if (from == null && to == null) return
    val enabled = !state.isTranslationInProgress
    val sourceLabel = stringResource(
        if (unsupported) R.string.translations_bottom_sheet_translate_from_unsupported_language
        else R.string.translations_bottom_sheet_translate_from,
    )
    val targetLabel = stringResource(R.string.translations_bottom_sheet_translate_to)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val twoColumns = maxWidth >= MIN_TWO_COLUMN_WIDTH * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (twoColumns && from != null && to != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LanguageSelector(sourceLabel, from, state.initialFrom, enabled, onFromSelected, Modifier.weight(1f))
                LanguageSelector(targetLabel, to, state.initialTo, enabled, onToSelected, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                from?.let { LanguageSelector(sourceLabel, it, state.initialFrom, enabled, onFromSelected) }
                to?.let { LanguageSelector(targetLabel, it, state.initialTo, enabled, onToSelected) }
            }
        }
    }
}

@Composable
private fun LanguageSelector(
    label: String,
    languages: List<Language>,
    current: Language?,
    enabled: Boolean,
    onSelect: (Language) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = DejavuPopup.ItemShape
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceContainerLowest)
                .border(1.dp, if (expanded) colors.primary else DejavuPopup.edgeColor, shape)
                .clickable(enabled = enabled && languages.isNotEmpty(), role = Role.Button) { expanded = true }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(
                    text = current?.localizedDisplayName
                        ?: stringResource(R.string.translations_bottom_sheet_default_dropdown_selection),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface,
                )
            }
            Icon(
                painter = iconPainter(iconsR.drawable.mozac_ic_chevron_down_24),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        DejavuDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = LANGUAGE_MENU_MAX_HEIGHT),
        ) {
            languages.forEach { language ->
                val name = language.localizedDisplayName ?: return@forEach
                DejavuMenuItem(
                    text = name,
                    modifier = Modifier.semantics { selected = language == current },
                    onClick = {
                        expanded = false
                        onSelect(language)
                    },
                    trailingIcon = {
                        if (language == current) {
                            Icon(
                                painter = iconPainter(iconsR.drawable.mozac_ic_checkmark_24),
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun TranslationWarning(state: TranslationsDialogState) {
    val message = when (state.error) {
        is TranslationError.CouldNotTranslateError ->
            stringResource(R.string.translation_error_could_not_translate_warning_text)
        is TranslationError.CouldNotLoadLanguagesError ->
            stringResource(R.string.translation_error_could_not_load_languages_warning_text)
        is TranslationError.LanguageNotSupportedError -> state.documentLangDisplayName?.let {
            stringResource(R.string.translation_error_language_not_supported_warning_text_2, it)
        }
        else -> null
    } ?: return
    TranslationNotice(message, isError = state.error !is TranslationError.LanguageNotSupportedError)
}

@Composable
internal fun TranslationNotice(message: String, isError: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = message,
        color = if (isError) colors.onErrorContainer else colors.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .background(if (isError) colors.errorContainer else colors.surfaceContainerHighest, DejavuPopup.ItemShape)
            .padding(12.dp),
    )
}

@Composable
private fun TranslationsDialogInfoMessage(learnMoreUrl: String, onLearnMoreClicked: () -> Unit) {
    val learnMoreText = stringResource(R.string.translations_bottom_sheet_info_message_learn_more)
    LinkText(
        text = stringResource(R.string.translations_bottom_sheet_info_message, learnMoreText),
        linkTextStates = listOf(
            LinkTextState(text = learnMoreText, url = learnMoreUrl, onClick = { onLearnMoreClicked() }),
        ),
        style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
        linkTextDecoration = TextDecoration.Underline,
    )
}

private val MIN_TWO_COLUMN_WIDTH = 400.dp
private val LANGUAGE_MENU_MAX_HEIGHT = 320.dp

@Preview
@Composable
private fun TranslationsDialogPreview(@PreviewParameter(PreviewThemeProvider::class) theme: Theme) {
    val languages = listOf(Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN, Locale.ITALIAN).map {
        Language(code = it.toLanguageTag(), localizedDisplayName = it.displayLanguage)
    }
    FirefoxTheme(theme) {
        TranslationsDialog(
            translationsDialogState = TranslationsDialogState(
                positiveButtonType = PositiveButtonType.Enabled,
                fromLanguages = languages,
                toLanguages = languages,
                initialFrom = languages[1],
                initialTo = languages[0],
            ),
            learnMoreUrl = "",
            showPageSettings = true,
            showFirstTime = true,
            onDismiss = {},
            onSettingClicked = {},
            onLearnMoreClicked = {},
            onPositiveButtonClicked = {},
            onNegativeButtonClicked = {},
            onFromSelected = {},
            onToSelected = {},
        )
    }
}
