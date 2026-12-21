/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.onboarding.continuous

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.shownPopupTheme
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.DejavuDialogCard
import org.mozilla.fenix.dejavu.ui.LocalPopupTheme
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.onboarding.view.Action
import org.mozilla.fenix.onboarding.view.OnboardingPageState
import org.mozilla.fenix.theme.FirefoxTheme

/**
 * A screen for displaying continuous onboarding.
 *
 * @param pageState The state of the onboarding page.
 * @param onCloseButtonClicked Executes when the close button is clicked.
 * @param removeDialogView Removes the dialog's view from the window.
 */
@Composable
fun ContinuousOnboardingScreen(
    pageState: OnboardingPageState,
    onCloseButtonClicked: () -> Unit,
    removeDialogView: () -> Unit,
) {
    Dialog(
        onDismissRequest = {
            // Intentionally unused. The dialog can only be dismissed via the close button or page actions.
        },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        CompositionLocalProvider(LocalPopupTheme provides shownPopupTheme()) {
            CardContent(
                pageState = pageState,
                onCloseButtonClicked = onCloseButtonClicked,
                removeDialogView = removeDialogView,
            )
        }

        LaunchedEffect(Unit) {
            pageState.onRecordImpressionEvent()
        }
    }
}

@Composable
private fun CardContent(
    pageState: OnboardingPageState,
    onCloseButtonClicked: () -> Unit,
    removeDialogView: () -> Unit,
) {
    // Disables the buttons after the first click, so a rapid double-tap can't trigger them twice.
    var isDismissed by remember { mutableStateOf(false) }

    fun dismissWith(action: () -> Unit) {
        if (isDismissed) return
        isDismissed = true
        action()
        removeDialogView()
    }

    DejavuDialogCard(
        title = pageState.title,
        icon = pageState.imageRes,
        titleAction = {
            IconButton(
                onClick = { dismissWith(onCloseButtonClicked) },
                enabled = !isDismissed,
            ) {
                Icon(
                    painter = iconPainter(iconsR.drawable.mozac_ic_cross_24),
                    contentDescription = stringResource(R.string.onboarding_home_content_description_close_button),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        buttons = {
            pageState.secondaryButton?.let { secondary ->
                DejavuDialogButton(
                    text = secondary.text,
                    onClick = { dismissWith(secondary.onClick) },
                    enabled = !isDismissed,
                )
            }
            DejavuDialogButton(
                text = pageState.primaryButton.text,
                onClick = { dismissWith(pageState.primaryButton.onClick) },
                style = DejavuButtonStyle.Primary,
                enabled = !isDismissed,
            )
        },
    ) {
        Text(text = pageState.description)
    }
}

@PreviewLightDark
@Composable
private fun ContinuousOnboardingScreenNotificationPreview() {
    FirefoxTheme {
        CardContent(
            pageState = OnboardingPageState(
                imageRes = R.drawable.dejavu_illustration_notifications,
                title = stringResource(R.string.dejavu_onboarding_notifications_title),
                description = stringResource(R.string.dejavu_onboarding_notifications_subtitle),
                primaryButton = Action(stringResource(R.string.nova_onboarding_notifications_button), onClick = {}),
                secondaryButton = Action(stringResource(R.string.nova_onboarding_negative_button), onClick = {}),
            ),
            onCloseButtonClicked = {},
            removeDialogView = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun ContinuousOnboardingScreenSyncPreview() {
    FirefoxTheme {
        CardContent(
            pageState = OnboardingPageState(
                imageRes = R.drawable.dejavu_illustration_devices,
                title = stringResource(R.string.nova_onboarding_sync_title),
                description = stringResource(R.string.nova_onboarding_sync_subtitle),
                primaryButton = Action(stringResource(R.string.nova_onboarding_sync_button), onClick = {}),
                secondaryButton = Action(stringResource(R.string.nova_onboarding_continue_button), onClick = {}),
            ),
            onCloseButtonClicked = {},
            removeDialogView = {},
        )
    }
}
