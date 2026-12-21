/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import mozilla.components.compose.base.theme.PreviewThemeProvider
import mozilla.components.compose.base.theme.Theme
import mozilla.components.concept.engine.translate.Language
import mozilla.components.concept.engine.translate.TranslationError
import mozilla.components.concept.engine.translate.TranslationPageSettings
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.compose.list.SwitchListItem
import org.mozilla.fenix.compose.list.TextListItem
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.DejavuDialogCard
import org.mozilla.fenix.dejavu.ui.DejavuPopup
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.theme.FirefoxTheme

@Composable
internal fun TranslationOptionsDialog(
    showGlobalSettings: Boolean,
    translationPageSettings: TranslationPageSettings? = null,
    translationPageSettingsError: TranslationError? = null,
    offerTranslation: Boolean? = null,
    initialFrom: Language? = null,
    onStateChange: (TranslationPageSettingsOption, Boolean) -> Unit,
    onBackClicked: () -> Unit,
    onDismiss: () -> Unit,
    onTranslationSettingsClicked: () -> Unit,
    aboutTranslationClicked: () -> Unit,
) {
    val always = translationPageSettings?.alwaysTranslateLanguage
    val never = translationPageSettings?.neverTranslateLanguage
    val neverSite = translationPageSettings?.neverTranslateSite

    DejavuDialogCard(
        title = stringResource(R.string.translation_option_bottom_sheet_title_heading),
        icon = R.drawable.dejavu_ic_settings_24,
        titleAction = { TranslationCloseButton(onDismiss) },
        buttons = {
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_back),
                onClick = onBackClicked,
            )
        },
    ) {
        if (translationPageSettingsError != null) {
            TranslationNotice(
                message = stringResource(R.string.translation_option_bottom_sheet_error_warning_text),
                isError = true,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        offerTranslation?.let {
            TranslationOption(
                type = TranslationPageSettingsOption.AlwaysOfferPopup(),
                label = stringResource(R.string.translation_option_bottom_sheet_always_translate),
                checked = it,
                enabled = always != true && never != true && neverSite != true,
                onStateChange = onStateChange,
            )
        }
        initialFrom?.localizedDisplayName?.let { language ->
            always?.let {
                TranslationOption(
                    type = TranslationPageSettingsOption.AlwaysTranslateLanguage(),
                    label = stringResource(R.string.translation_option_bottom_sheet_always_translate_in_language, language),
                    checked = it,
                    enabled = neverSite != true,
                    onStateChange = onStateChange,
                )
            }
            never?.let {
                TranslationOption(
                    type = TranslationPageSettingsOption.NeverTranslateLanguage(),
                    label = stringResource(R.string.translation_option_bottom_sheet_never_translate_in_language, language),
                    checked = it,
                    enabled = neverSite != true,
                    onStateChange = onStateChange,
                )
            }
        }
        neverSite?.let {
            TranslationOption(
                type = TranslationPageSettingsOption.NeverTranslateSite(),
                label = stringResource(R.string.translation_option_bottom_sheet_never_translate_site),
                checked = it,
                enabled = true,
                onStateChange = onStateChange,
            )
        }
        if (showGlobalSettings) {
            TranslationLink(
                stringResource(R.string.translation_option_bottom_sheet_translation_settings),
                onTranslationSettingsClicked,
            )
        }
        TranslationLink(
            stringResource(R.string.translation_option_bottom_sheet_about_translations, stringResource(R.string.firefox)),
            aboutTranslationClicked,
        )
    }
}

@Composable
private fun TranslationOption(
    type: TranslationPageSettingsOption,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onStateChange: (TranslationPageSettingsOption, Boolean) -> Unit,
) {
    SwitchListItem(
        label = label,
        checked = checked,
        description = if (checked) type.descriptionId?.let { stringResource(it) } else null,
        maxLabelLines = Int.MAX_VALUE,
        maxDescriptionLines = Int.MAX_VALUE,
        enabled = enabled,
        showSwitchAfter = true,
        modifier = Modifier.clip(DejavuPopup.ItemShape),
        onClick = { onStateChange(type, it) },
    )
    if (type.hasDivider) {
        HorizontalDivider(color = DejavuPopup.edgeColor)
    }
}

@Composable
private fun TranslationLink(label: String, onClick: () -> Unit) {
    TextListItem(
        label = label,
        modifier = Modifier.fillMaxWidth().clip(DejavuPopup.ItemShape),
        maxLabelLines = Int.MAX_VALUE,
        iconPainter = iconPainter(iconsR.drawable.mozac_ic_chevron_right_24),
        onClick = onClick,
    )
}

@Preview
@Composable
private fun TranslationSettingsPreview(@PreviewParameter(PreviewThemeProvider::class) theme: Theme) {
    FirefoxTheme(theme) {
        TranslationOptionsDialog(
            translationPageSettings = TranslationPageSettings(
                alwaysTranslateLanguage = false,
                neverTranslateLanguage = true,
                neverTranslateSite = false,
            ),
            initialFrom = Language("es", "Spanish"),
            offerTranslation = true,
            onStateChange = { _, _ -> },
            showGlobalSettings = true,
            onBackClicked = {},
            onDismiss = {},
            onTranslationSettingsClicked = {},
            aboutTranslationClicked = {},
        )
    }
}
