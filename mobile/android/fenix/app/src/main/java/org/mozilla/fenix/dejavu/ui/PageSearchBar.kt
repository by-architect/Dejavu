/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import mozilla.components.browser.toolbar.R as toolbarR
import mozilla.components.compose.base.button.IconButton
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R

// The size of the text, as in the field History searches in, the address bar's.
private const val TEXT_SIZE = 15

/**
 * The search bar of Dejavu's pages, like the bookmarks, the downloads and the settings, drawn as the field History
 * searches in: a pill over a hairline, with a back button that ends the search at its start, and a button that clears
 * the text at its end while there is text. It keeps the text itself and tells every change to [onQueryChange], so
 * typing stays smooth while the page searches.
 *
 * @param initialQuery The text it starts with.
 * @param hint What it shows while nothing is typed.
 * @param onQueryChange Called with the text after each change.
 * @param onBack Called when its back button is tapped.
 * @param modifier The [Modifier] of the bar.
 * @param focusOnShow Whether the field takes the focus, and the keyboard comes up, once it shows.
 * @param onFocusChange Called when the field gains or loses the focus.
 */
@Composable
internal fun PageSearchBar(
    initialQuery: String,
    hint: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    focusOnShow: Boolean = true,
    onFocusChange: (Boolean) -> Unit = {},
) {
    val state = rememberTextFieldState(initialQuery)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val queryChanged by rememberUpdatedState(onQueryChange)
    val colors = MaterialTheme.colorScheme

    Surface(color = colors.surface, modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(all = 8.dp)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceContainerHighest),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    contentDescription = stringResource(R.string.bookmark_close_search_description),
                ) {
                    Icon(
                        painter = painterResource(iconsR.drawable.mozac_ic_back_24),
                        contentDescription = null,
                        tint = colors.onSurface,
                    )
                }

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) {
                        Text(
                            text = hint,
                            style =
                                LocalTextStyle.current.merge(fontSize = TEXT_SIZE.sp, color = colors.onSurfaceVariant),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                    }
                    BasicTextField(
                        state = state,
                        textStyle = TextStyle(fontSize = TEXT_SIZE.sp, color = colors.onSurface),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        },
                        modifier =
                            Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged {
                                onFocusChange(it.isFocused)
                            },
                    )
                }

                if (state.text.isNotEmpty()) {
                    IconButton(
                        onClick = { state.clearText() },
                        contentDescription = stringResource(toolbarR.string.mozac_clear_button_description),
                    ) {
                        Icon(
                            painter = painterResource(iconsR.drawable.mozac_ic_cross_circle_fill_24),
                            contentDescription = null,
                            tint = colors.onSurface,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(16.dp))
                }
            }

            HorizontalDivider(modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    LaunchedEffect(Unit) {
        if (focusOnShow) focusRequester.requestFocus()
        snapshotFlow { state.text.toString() }.drop(1).collect { queryChanged(it) }
    }
}
