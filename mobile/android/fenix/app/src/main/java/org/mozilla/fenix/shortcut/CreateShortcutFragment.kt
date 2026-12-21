/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.shortcut

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.URLUtil
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.shownPopupTheme
import org.mozilla.fenix.dejavu.containers.DejavuContainerStorage
import org.mozilla.fenix.dejavu.home.SiteIcon
import org.mozilla.fenix.dejavu.home.displayTitle
import org.mozilla.fenix.dejavu.shortcuts.WebsiteShortcuts
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.DejavuDialogCard
import org.mozilla.fenix.dejavu.ui.DejavuTextField
import org.mozilla.fenix.dejavu.ui.LocalPopupTheme
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.ext.requireComponents
import org.mozilla.fenix.theme.FirefoxTheme

open class CreateShortcutFragment : DialogFragment() {
    protected open val showXiaomiDisclaimer = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, 0)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tab = requireComponents.core.store.state.selectedTab
        if (tab == null || tab.content.private || !URLUtil.isNetworkUrl(tab.content.url)) {
            dismiss()
            return
        }
        (view as ComposeView).setContent {
            FirefoxTheme {
                CompositionLocalProvider(LocalPopupTheme provides shownPopupTheme(tab.id)) {
                    ShortcutDialog(
                        tab = tab,
                        showXiaomiDisclaimer = showXiaomiDisclaimer,
                        onCancel = ::dismiss,
                        onAdd = { name ->
                            addShortcut(tab, name)
                            dismiss()
                        },
                    )
                }
            }
        }
    }

    protected open fun addShortcut(tab: TabSessionState, name: String) {
        val context = requireContext().applicationContext
        val shortcuts = requireComponents.core.webAppShortcutManager
        // Dejavu: the shortcut opens in the workspace and the container of the tab it is made from.
        val workspaces = WorkspaceRepository.peek()?.state?.value
        val containers = DejavuContainerStorage.get(context)
        requireActivity().lifecycleScope.launch {
            // Keep the chosen page and name even when the site offers a web app with a different start URL.
            val basic = shortcuts.buildBasicShortcut(context, tab, name)
            val intent = WebsiteShortcuts.withPlaceOf(Intent(basic.intent), tab, workspaces, containers::isTemporary)
            val shortcut = ShortcutInfoCompat.Builder(basic).setIntent(intent).build()
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }
    }
}

@Composable
private fun ShortcutDialog(
    tab: TabSessionState,
    showXiaomiDisclaimer: Boolean,
    onCancel: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var name by rememberSaveable(tab.id, tab.content.url) { mutableStateOf(tab.displayTitle) }
    val packageName = LocalContext.current.packageName
    DejavuDialogCard(
        title = stringResource(R.string.add_to_homescreen_title),
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        buttons = {
            DejavuDialogButton(
                text = stringResource(R.string.add_to_homescreen_cancel),
                onClick = onCancel,
                modifier = Modifier.testTag("$packageName:id/cancel_button"),
            )
            DejavuDialogButton(
                text = stringResource(R.string.add_to_homescreen_add),
                onClick = { onAdd(name.trim()) },
                style = DejavuButtonStyle.Primary,
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("$packageName:id/add_button"),
            )
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            SiteIcon(url = tab.content.url, icon = tab.content.icon, size = 32.dp)
            DejavuTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.add_to_homescreen_text_placeholder),
                modifier = Modifier.weight(1f).padding(start = 12.dp).testTag("$packageName:id/shortcut_text"),
            )
        }
        if (showXiaomiDisclaimer) {
            Text(
                text = stringResource(R.string.browser_menu_add_to_homescreen_xiaomi),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
