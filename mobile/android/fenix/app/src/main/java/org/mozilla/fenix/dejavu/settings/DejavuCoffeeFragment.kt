/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.fragment.findNavController
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.DejavuLinks
import org.mozilla.fenix.ext.openToBrowser
import org.mozilla.fenix.ext.requireComponents

class DejavuCoffeeFragment : DejavuComposeFragment(R.string.dejavu_coffee_title) {
    @Composable
    override fun DejavuScreen() {
        val client = requireComponents.core.client
        var attempt by remember { mutableIntStateOf(0) }
        key(attempt) {
            val month by
                remember(client) { coffeeMonths(client) }
                    .collectAsStateWithLifecycle(initialValue = null, minActiveState = Lifecycle.State.RESUMED)
            CoffeePage(
                month = month,
                retry = { attempt++ },
                donate = {
                    findNavController().openToBrowser()
                    requireComponents.useCases.fenixBrowserUseCases.loadUrlOrSearch(
                        searchTermOrURL = DejavuLinks.BUY_ME_A_COFFEE,
                        newTab = true,
                    )
                },
            )
        }
    }
}

@Composable
internal fun CoffeePage(month: CoffeeMonth?, retry: () -> Unit, donate: () -> Unit) {
    val supporters = month?.supporters
    val locale = LocalConfiguration.current.locales[0]
    val monthLabel = remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale)
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            Column(Modifier.settingsCard(0, 1).padding(16.dp)) {
                Button(
                    onClick = donate,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors =
                        ButtonDefaults.buttonColors(containerColor = Color(0xFFFFDD00), contentColor = Color.Black),
                ) {
                    Icon(painterResource(R.drawable.dejavu_ic_coffee_24), contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.dejavu_settings_coffee), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(16.dp))
                if (month == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(
                        text = LocalContext.current.coffeeProgress(month.month, month.usdCents),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    month.usdCents?.let { cents ->
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (cents.toFloat() / GOAL_CENTS).coerceAtMost(1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                        )
                    }
                }
            }
            SettingsHeader(stringResource(R.string.dejavu_coffee_supporters))
        }
        when {
            month == null -> Unit
            supporters == null ->
                item {
                    Column(Modifier.fillMaxWidth().settingsCard(0, 1).padding(16.dp)) {
                        Text(
                            stringResource(R.string.dejavu_coffee_unavailable),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(onClick = retry) { Text(stringResource(R.string.download_retry_action)) }
                    }
                }
            supporters.isEmpty() -> item { SettingsHint(stringResource(R.string.dejavu_coffee_empty)) }
            else -> supporterRows(month.month, supporters)
        }
        month?.history?.forEach { (date, names) ->
            item(key = date.toString()) { SettingsHeader(monthLabel.format(date)) }
            supporterRows(date, names)
        }
    }
}

private fun LazyListScope.supporterRows(month: YearMonth, names: List<String>) {
    itemsIndexed(names, key = { _, name -> "$month/$name" }) { index, name ->
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .settingsCard(index, names.size)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SupporterAvatar(name)
            Spacer(Modifier.width(16.dp))
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SupporterAvatar(name: String) {
    val (background, foreground) =
        when (name.hashCode().mod(5)) {
            0 -> R.color.dejavu_accent_blue_container to R.color.dejavu_accent_blue
            1 -> R.color.dejavu_accent_green_container to R.color.dejavu_accent_green
            2 -> R.color.dejavu_accent_purple_container to R.color.dejavu_accent_purple
            3 -> R.color.dejavu_accent_orange_container to R.color.dejavu_accent_orange
            else -> R.color.dejavu_accent_pink_container to R.color.dejavu_accent_pink
        }
    Box(
        Modifier.size(44.dp).background(colorResource(background), CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.substring(0, name.offsetByCodePoints(0, 1)).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colorResource(foreground),
        )
    }
}
