/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.navigation.NavController
import java.security.cert.X509Certificate
import java.text.DateFormat
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.compose.base.utils.parseHtml
import mozilla.components.concept.engine.Engine
import mozilla.components.compose.menu.store.MenuStore
import mozilla.components.lib.state.ext.observeAsComposableState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.NavGraphDirections
import org.mozilla.fenix.R
import org.mozilla.fenix.addons.findWebExtensionMenuAction
import org.mozilla.fenix.components.Components
import org.mozilla.fenix.components.components
import org.mozilla.fenix.components.menu.store.MenuAction
import org.mozilla.fenix.dejavu.browser.BlockerState
import org.mozilla.fenix.dejavu.browser.CertificateFacts
import org.mozilla.fenix.dejavu.browser.ConnectionFacts
import org.mozilla.fenix.dejavu.browser.PageKind
import org.mozilla.fenix.dejavu.browser.Protection
import org.mozilla.fenix.dejavu.browser.ShieldLook
import org.mozilla.fenix.dejavu.browser.Transparency
import org.mozilla.fenix.dejavu.browser.UBlockOrigin
import org.mozilla.fenix.dejavu.browser.blockerStateOf
import org.mozilla.fenix.dejavu.browser.blocksTrackers
import org.mozilla.fenix.dejavu.browser.cipherNameOf
import org.mozilla.fenix.dejavu.browser.currentBarsLayout
import org.mozilla.fenix.dejavu.browser.domainOf
import org.mozilla.fenix.dejavu.browser.isDnsException
import org.mozilla.fenix.dejavu.browser.isIpAddress
import org.mozilla.fenix.dejavu.browser.isOutdatedTls
import org.mozilla.fenix.dejavu.browser.keyExchangeNameOf
import org.mozilla.fenix.dejavu.browser.pageKindOf
import org.mozilla.fenix.dejavu.browser.shieldLookOf
import org.mozilla.fenix.dejavu.browser.withDnsException
import org.mozilla.fenix.dejavu.home.SiteIcon
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.settings.doh.DefaultDohSettingsProvider
import org.mozilla.fenix.settings.doh.ProtectionLevel
import org.mozilla.fenix.settings.doh.Provider
import org.mozilla.fenix.trackingprotection.TrackerBuckets
import org.mozilla.fenix.trackingprotection.TrackingProtectionCategory

/**
 * The site's shield, which grows out of the address bar from the shield at its start (#327), in place of Firefox's
 * panel of the site's protections: how the connection is secured, down to the TLS version, the cipher, the key
 * exchange and the certificate with its key and signature; the trackers blocked, with the switch that makes the site
 * an exception to tracking protection; what uBlock Origin does on the site; secure DNS, whether the site was looked up
 * through it and the switch that makes the site an exception to it (#330); the site's permissions; and buttons to
 * clear the site's cookies and data and to open the protection settings.
 *
 * @param menuStore Fenix's menu store, which opens the extensions as the "More" menu does.
 * @param navController Opens the protection settings.
 * @param onDismiss Removes the panel, once it shrank back into the address bar.
 */
@Composable
internal fun ShieldPanel(menuStore: MenuStore, navController: NavController, onDismiss: () -> Unit) {
    FloatingPanel(bar = PanelBar.addressBarIn(currentBarsLayout()), swipe = ShieldSwipe, onDismiss = onDismiss) {
        val closer = LocalMenuCloser.current ?: return@FloatingPanel
        val tab by components.core.store.observeAsComposableState { it.selectedTab }
        val current = tab ?: return@FloatingPanel
        key(current.id) {
            ShieldContent(current, menuStore, navController, closer)
        }
    }
}

@Composable
private fun ShieldContent(
    tab: TabSessionState,
    menuStore: MenuStore,
    navController: NavController,
    closer: MenuCloser,
) {
    val fenix = components
    val kind = pageKindOf(tab.content.url, tab.content.securityInfo)
    val facts = rememberConnectionFacts(tab)
    var clearing by remember { mutableStateOf(false) }
    val openSettings = {
        closer.closeBy { navController.navigate(NavGraphDirections.actionGlobalDejavuTrackingProtection()) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        ShieldHeader(tab, kind)
        when (kind) {
            PageKind.LOCAL_FILE -> NoteCard(stringResource(R.string.dejavu_shield_local_file))
            PageKind.BUILT_IN -> NoteCard(
                stringResource(R.string.dejavu_shield_built_in_detail, stringResource(R.string.app_name)),
            )
            PageKind.SECURE, PageKind.NOT_SECURE, PageKind.LOADING -> {
                ConnectionCard(
                    tab = tab,
                    kind = kind,
                    facts = facts,
                    onViewCertificate = { chain -> closer.close { fenix.viewCertificates(tab, chain) } },
                )
                BlockingCard(tab, menuStore, closer, onSettings = openSettings)
                SecureDnsCard(tab, facts, onSettings = openSettings)
                PermissionsCard(tab)
                ShieldButtons(
                    canClearData = !tab.content.private,
                    onClearData = { clearing = true },
                    onSettings = openSettings,
                )
            }
        }
    }

    if (clearing) {
        ClearSiteDataDialog(
            host = tab.content.url.toUri().host.orEmpty(),
            onDismiss = { clearing = false },
            onCleared = { closer.close() },
        )
    }
}

/** The details of the encrypted connection of [tab]'s page, asked for again whenever its page or security changes. */
@Composable
private fun rememberConnectionFacts(tab: TabSessionState): ConnectionFacts? {
    var facts by remember { mutableStateOf<ConnectionFacts?>(null) }
    val session = tab.engineState.engineSession as? GeckoEngineSession
    LaunchedEffect(session, tab.content.url, tab.content.securityInfo) {
        session?.connectionDetails { details -> facts = details?.let { ConnectionFacts.of(it) } }
    }
    return facts
}

/** The site's icon and domain, with what the shield says about the site in a word, in the color of its look. */
@Composable
private fun ShieldHeader(tab: TabSessionState, kind: PageKind) {
    val look = shieldLookOf(kind, tab.blocksTrackers)
    val tone = look.tone()
    val headline = when (kind) {
        PageKind.LOADING -> stringResource(R.string.dejavu_shield_checking)
        PageKind.BUILT_IN -> stringResource(R.string.dejavu_shield_built_in, stringResource(R.string.app_name))
        else -> stringResource(look.description)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            SiteIcon(url = tab.content.url, size = SITE_ICON_SIZE, isPrivate = tab.content.private)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 22.dp, top = 22.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(tone.copy(alpha = TONE_ALPHA)),
            ) {
                Icon(
                    painter = iconPainter(look.icon),
                    contentDescription = null,
                    tint = tone,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = domainOf(tab.content.url) ?: tab.content.title.ifBlank { tab.content.url },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (look == ShieldLook.NEUTRAL) MaterialTheme.colorScheme.onSurfaceVariant else tone,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The color that goes with the shield's look: calm when protected, a warning when not secure. */
@Composable
private fun ShieldLook.tone(): Color = when (this) {
    ShieldLook.PROTECTED -> MaterialTheme.colorScheme.primary
    ShieldLook.NOT_SECURE -> MaterialTheme.colorScheme.error
    ShieldLook.UNPROTECTED -> MaterialTheme.colorScheme.tertiary
    ShieldLook.LOCAL_FILE, ShieldLook.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** A card that only tells [text] about the page, for pages without a website behind them. */
@Composable
private fun NoteCard(text: String) {
    Column(modifier = Modifier.card()) {
        ShieldRow(
            icon = iconsR.drawable.mozac_ic_information_24,
            text = text,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            small = true,
            textMaxLines = Int.MAX_VALUE,
        )
    }
}

/**
 * How the connection is secured: secure or not and who verified the site, what makes it stand out at a glance, like
 * TLS 1.3, HTTP/3 or a post-quantum key exchange, and the technical details below that, the certificate among them.
 * Its certificates are viewed in full with [onViewCertificate].
 */
@Composable
private fun ConnectionCard(
    tab: TabSessionState,
    kind: PageKind,
    facts: ConnectionFacts?,
    onViewCertificate: (List<X509Certificate>) -> Unit,
) {
    val chain = facts?.chain?.takeIf { it.isNotEmpty() } ?: listOfNotNull(tab.content.securityInfo.certificate)
    val certificate = remember(chain) { chain.firstOrNull()?.let { CertificateFacts.of(it) } }
    var qwac by remember { mutableStateOf<X509Certificate?>(null) }
    LaunchedEffect(tab.engineState.engineSession, tab.content.url) {
        if (kind == PageKind.SECURE) tab.engineState.engineSession?.qwacStatus { qwac = it }
    }
    var expanded by remember { mutableStateOf(false) }
    val error = MaterialTheme.colorScheme.error

    Column(modifier = Modifier.card()) {
        when {
            kind == PageKind.SECURE -> ShieldRow(
                icon = iconsR.drawable.mozac_ic_lock_24,
                text = stringResource(R.string.connection_security_panel_secure),
                detail = (certificate?.issuerOrganization ?: tab.content.securityInfo.issuer.takeIf { it.isNotBlank() })
                    ?.let { stringResource(R.string.connection_security_panel_verified_by, it) },
                iconTint = MaterialTheme.colorScheme.primary,
            )
            kind == PageKind.LOADING -> ShieldRow(
                icon = iconsR.drawable.mozac_ic_lock_24,
                text = stringResource(R.string.dejavu_shield_checking),
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            facts?.certificateException == true -> ShieldRow(
                icon = iconsR.drawable.mozac_ic_lock_warning_24,
                text = stringResource(R.string.connection_security_panel_not_secure),
                detail = stringResource(R.string.dejavu_shield_certificate_exception),
                iconTint = error,
            )
            else -> ShieldRow(
                icon = iconsR.drawable.mozac_ic_lock_slash_24,
                text = stringResource(R.string.connection_security_panel_not_secure),
                detail = stringResource(R.string.dejavu_shield_not_secure),
                iconTint = error,
            )
        }
        if (facts != null) FactChips(facts)
        if (facts != null || certificate != null) {
            ExpandRow(
                text = stringResource(R.string.dejavu_shield_technical_details),
                expanded = expanded,
                onClick = { expanded = !expanded },
            )
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.padding(bottom = 12.dp)) {
                    facts?.let { ConnectionFactRows(it) }
                    certificate?.let { CertificateFactRows(it, facts, chain, qwac) }
                    if (chain.isNotEmpty()) {
                        Row(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
                            CardButton(
                                icon = iconsR.drawable.mozac_ic_lock_24,
                                label = stringResource(R.string.dejavu_shield_view_certificate),
                                onClick = { onViewCertificate(chain) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What makes the connection stand out, each in a small label: its TLS and HTTP versions, and what it adds. */
@Composable
private fun FactChips(facts: ConnectionFacts) {
    val chips = buildList {
        facts.protocol?.let { add(it to isOutdatedTls(it)) }
        facts.httpVersion?.let { add(it to false) }
        if (facts.isPostQuantum) add(stringResource(R.string.dejavu_shield_post_quantum) to false)
        if (facts.encryptedClientHello) add("ECH" to false)
        if (facts.strictTransportSecurity) add("HSTS" to false)
        if (facts.extendedValidation) add("EV" to false)
    }
    if (chips.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 10.dp),
    ) {
        chips.forEach { (text, warns) ->
            val color = if (warns) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(color.copy(alpha = TONE_ALPHA))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** The details of the connection itself: protocol, cipher, key exchange, signature, HTTP version and what it adds. */
@Composable
private fun ConnectionFactRows(facts: ConnectionFacts) {
    SectionLabel(stringResource(R.string.dejavu_shield_connection))
    facts.protocol?.let { protocol ->
        FactRow(
            label = stringResource(R.string.dejavu_shield_protocol),
            value = protocol,
            detail = stringResource(R.string.dejavu_shield_outdated_tls).takeIf { isOutdatedTls(protocol) },
            warns = isOutdatedTls(protocol),
        )
    }
    facts.cipherSuite?.let { suite ->
        FactRow(
            label = stringResource(R.string.dejavu_shield_cipher),
            value = if (facts.secretKeyBits > 0) {
                stringResource(R.string.dejavu_shield_cipher_bits, cipherNameOf(suite), facts.secretKeyBits)
            } else {
                cipherNameOf(suite)
            },
            detail = suite,
            monospaceDetail = true,
        )
    }
    facts.keyExchange?.let { group ->
        FactRow(
            label = stringResource(R.string.dejavu_shield_key_exchange),
            value = keyExchangeNameOf(group),
            detail = stringResource(R.string.dejavu_shield_post_quantum_detail).takeIf { facts.isPostQuantum },
        )
    }
    facts.signatureScheme?.let {
        FactRow(label = stringResource(R.string.dejavu_shield_handshake_signature), value = it)
    }
    facts.httpVersion?.let {
        FactRow(label = stringResource(R.string.dejavu_shield_http), value = it)
    }
    FactRow(
        label = stringResource(R.string.dejavu_shield_ech),
        value = yesOrNo(facts.encryptedClientHello),
        detail = stringResource(
            if (facts.encryptedClientHello) R.string.dejavu_shield_ech_on else R.string.dejavu_shield_ech_off,
        ),
    )
    FactRow(
        label = stringResource(R.string.dejavu_shield_hsts),
        value = yesOrNo(facts.strictTransportSecurity),
        detail = stringResource(
            if (facts.strictTransportSecurity) R.string.dejavu_shield_hsts_on else R.string.dejavu_shield_hsts_off,
        ),
    )
    FactRow(
        label = stringResource(R.string.dejavu_shield_transparency),
        value = stringResource(
            when (facts.transparency) {
                Transparency.COMPLIANT -> R.string.dejavu_shield_transparency_compliant
                Transparency.NOT_COMPLIANT -> R.string.dejavu_shield_transparency_not_compliant
                Transparency.NOT_APPLICABLE -> R.string.dejavu_shield_transparency_not_applicable
            },
        ),
        warns = facts.transparency == Transparency.NOT_COMPLIANT,
    )
}

@Composable
private fun yesOrNo(yes: Boolean): String =
    stringResource(if (yes) R.string.dejavu_shield_yes else R.string.dejavu_shield_no)

/**
 * The details of the site's [certificate]: to whom and by whom it was issued, how long it is valid, its key and
 * signature, serial number and fingerprint, its chain of trust from [chain] and whether its root is the browser's own,
 * from [facts], and the qualified certificate [qwac] when the site has one.
 */
@Composable
private fun CertificateFactRows(
    certificate: CertificateFacts,
    facts: ConnectionFacts?,
    chain: List<X509Certificate>,
    qwac: X509Certificate?,
) {
    val dates = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val daysLeft = remember(certificate) { certificate.daysLeft() }
    SectionLabel(stringResource(R.string.dejavu_shield_certificate))
    FactRow(
        label = stringResource(R.string.dejavu_shield_issued_to),
        value = certificate.subjectName ?: certificate.subjectOrganization.orEmpty(),
        detail = listOfNotNull(
            certificate.subjectOrganization?.takeIf { certificate.subjectName != null },
            pluralStringResource(R.plurals.dejavu_shield_other_names, certificate.otherNames, certificate.otherNames)
                .takeIf { certificate.otherNames > 0 },
        ).joinToString("\n").ifEmpty { null },
    )
    FactRow(
        label = stringResource(R.string.dejavu_shield_issued_by),
        value = certificate.issuerOrganization ?: certificate.issuerName.orEmpty(),
        detail = certificate.issuerName?.takeIf { certificate.issuerOrganization != null },
    )
    FactRow(
        label = stringResource(R.string.dejavu_shield_valid),
        value = stringResource(
            R.string.dejavu_shield_valid_dates,
            dates.format(certificate.validFrom),
            dates.format(certificate.validUntil),
        ),
        detail = if (daysLeft < 0) {
            stringResource(R.string.dejavu_shield_expired)
        } else {
            pluralStringResource(R.plurals.dejavu_shield_expires_in, daysLeft.toInt(), daysLeft.toInt())
        },
        warns = daysLeft < EXPIRY_WARNING_DAYS,
    )
    certificate.publicKey?.let { key ->
        FactRow(
            label = stringResource(R.string.dejavu_shield_public_key),
            value = when {
                key.curve != null -> "${key.algorithm} ${key.curve}"
                key.bits != null -> stringResource(R.string.dejavu_shield_key_bits, key.algorithm, key.bits)
                else -> key.algorithm
            },
            detail = key.bits?.takeIf { key.curve != null }
                ?.let { stringResource(R.string.dejavu_shield_key_bits_only, it) },
        )
    }
    FactRow(
        label = stringResource(R.string.dejavu_shield_signature),
        value = certificate.signature.hash?.let {
            stringResource(R.string.dejavu_shield_signed_with, it, certificate.signature.algorithm)
        } ?: certificate.signature.algorithm,
    )
    if (chain.size > 1) {
        FactRow(
            label = stringResource(R.string.dejavu_shield_chain),
            value = remember(chain) { chain.mapNotNull { CertificateFacts.of(it).shownName } }.joinToString("\n"),
            detail = facts?.let {
                stringResource(
                    if (it.builtInRoot) R.string.dejavu_shield_root_built_in else R.string.dejavu_shield_root_added,
                    stringResource(R.string.app_name),
                )
            },
            warns = facts?.builtInRoot == false,
        )
    }
    qwac?.let {
        FactRow(
            label = stringResource(R.string.dejavu_shield_qualified),
            value = remember(it) { CertificateFacts.of(it).subjectOrganization }.orEmpty(),
            detail = stringResource(R.string.connection_security_panel_qualified_certificate),
        )
    }
    LongFactRow(label = stringResource(R.string.dejavu_shield_serial), value = certificate.serialNumber)
    LongFactRow(label = stringResource(R.string.dejavu_shield_fingerprint), value = certificate.sha256Fingerprint)
}

/**
 * Tracking protection on the site, with the switch that makes the site an exception to it and the trackers it blocked
 * by kind, each kind listing its trackers when tapped, then uBlock Origin on the site.
 */
@Composable
private fun BlockingCard(tab: TabSessionState, menuStore: MenuStore, closer: MenuCloser, onSettings: () -> Unit) {
    val fenix = components
    val protection = tab.trackingProtection
    val blocks = tab.blocksTrackers
    val buckets = remember { TrackerBuckets() }
    var bucketChanges by remember { mutableIntStateOf(0) }
    LaunchedEffect(protection.blockedTrackers.size, blocks) {
        fenix.useCases.trackingProtectionUseCases.fetchTrackingLogs(
            tabId = tab.id,
            onSuccess = { logs ->
                buckets.updateIfNeeded(logs)
                bucketChanges++
            },
            onError = {},
        )
    }
    val blocked = remember(bucketChanges) {
        TrackingProtectionCategory.entries.mapNotNull { category ->
            buckets.get(category, blocked = true).takeIf { it.isNotEmpty() }?.let { category to it }
        }
    }
    val count = protection.blockedTrackers.size

    Column(modifier = Modifier.card()) {
        SwitchShieldRow(
            icon = if (blocks) R.drawable.dejavu_ic_shield_24 else R.drawable.dejavu_ic_shield_off_24,
            text = stringResource(R.string.dejavu_settings_tracking_protection),
            detail = when {
                !protection.enabled -> stringResource(R.string.dejavu_shield_trackers_unavailable)
                !blocks -> stringResource(R.string.dejavu_shield_trackers_off_here)
                count == 0 -> stringResource(R.string.dejavu_shield_trackers_none)
                else -> pluralStringResource(R.plurals.trackers_blocked_count_2, count, count)
            },
            checked = blocks,
            enabled = protection.enabled,
            iconTint = if (blocks) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            onChange = { on ->
                val useCases = fenix.useCases.trackingProtectionUseCases
                if (on) useCases.removeException(tab.id) else useCases.addException(tab.id)
                fenix.useCases.sessionUseCases.reload(tab.id)
            },
            onDisabledClick = onSettings,
        )
        if (blocks) {
            blocked.forEach { (category, trackers) ->
                TrackerCategoryRow(category, trackers.map { it.url.toUri().host ?: it.url }.distinct())
            }
        }
        RowDivider()
        BlockerRow(tab, menuStore, closer)
    }
}

/** A kind of trackers blocked, with how many; tapping it lists the hosts of the trackers. */
@Composable
private fun TrackerCategoryRow(category: TrackingProtectionCategory, hosts: List<String>) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(start = 56.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(
                painter = iconPainter(category.icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(category.title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = hosts.size.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Chevron(expanded)
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(modifier = Modifier.padding(start = 84.dp, end = 16.dp, bottom = 6.dp)) {
                hosts.forEach { host ->
                    Text(
                        text = host,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * uBlock Origin on the site (see [UBlockOrigin]): blocking, with how many requests it blocked on the page, turned off
 * for the site, or why it does not run here. Tapping it opens its own panel, where it is turned off and on for the
 * site; one that is not there can be added, and one that is turned off is turned on in the extensions.
 */
@Composable
private fun BlockerRow(tab: TabSessionState, menuStore: MenuStore, closer: MenuCloser) {
    val context = LocalContext.current
    val fenix = components
    val extension by fenix.core.store.observeAsComposableState { it.extensions[UBlockOrigin.ID] }
    var asked by remember { mutableStateOf(false) }
    val due = remember(extension) { fenix.readOnMainThread { UBlockOrigin.blocksAds(context) } }
    val action = extension?.browserAction?.copyWithOverride(tab.extensionState[UBlockOrigin.ID]?.browserAction)
    val state = blockerStateOf(extension, action?.title, tab.content.private, adding = asked || due)
    val iconSize = with(LocalDensity.current) { SHIELD_ROW_ICON_SIZE.roundToPx() }
    val icon by produceState<Bitmap?>(null, action?.loadIcon) { value = action?.loadIcon?.invoke(iconSize) }
    val onClick: (() -> Unit)? = when (state) {
        is BlockerState.On, BlockerState.OffForSite -> {
            {
                closer.close {
                    fenix.core.store.state.findWebExtensionMenuAction(UBlockOrigin.ID, isPageAction = false)?.onClick()
                }
            }
        }
        BlockerState.TurnedOff, BlockerState.NotInPrivateTabs -> {
            { closer.closeBy { menuStore.dispatch(MenuAction.Navigate.ManageExtensions) } }
        }
        BlockerState.Missing -> {
            {
                asked = true
                UBlockOrigin.setBlocksAds(context, true)
            }
        }
        BlockerState.Adding -> null
    }
    ShieldRow(
        leading = { BlockerIcon(icon) },
        text = extension?.name ?: UBLOCK_ORIGIN,
        detail = blockerDetail(state),
        detailColor = if (state.warns) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        onClick = onClick,
        trailing = if (state == BlockerState.Missing) {
            { ActionLabel(stringResource(R.string.dejavu_shield_ublock_add)) }
        } else {
            null
        },
    )
}

/** Whether uBlock Origin does not block on the page although it is there. */
private val BlockerState.warns: Boolean
    get() = this is BlockerState.OffForSite || this is BlockerState.TurnedOff || this is BlockerState.NotInPrivateTabs

/** What the shield says about uBlock Origin in [state]. */
@Composable
private fun blockerDetail(state: BlockerState): String = when (state) {
    is BlockerState.On -> when (val blocked = state.blocked) {
        null -> stringResource(R.string.dejavu_shield_ublock_on)
        "0" -> stringResource(R.string.dejavu_shield_ublock_none)
        else -> stringResource(R.string.dejavu_shield_ublock_blocked, blocked)
    }
    BlockerState.OffForSite -> stringResource(R.string.dejavu_shield_ublock_off_here)
    BlockerState.TurnedOff -> stringResource(R.string.dejavu_shield_ublock_turned_off)
    BlockerState.NotInPrivateTabs -> stringResource(R.string.dejavu_shield_ublock_private)
    BlockerState.Missing -> stringResource(R.string.dejavu_shield_ublock_missing)
    BlockerState.Adding -> stringResource(R.string.dejavu_shield_ublock_adding)
}

/** uBlock Origin's own [icon] as it shows for the page, or the extensions icon until it is loaded. */
@Composable
private fun BlockerIcon(icon: Bitmap?) {
    if (icon != null) {
        Image(bitmap = icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(SHIELD_ROW_ICON_SIZE))
    } else {
        Icon(
            painter = iconPainter(R.drawable.dejavu_ic_extensions_24),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(SHIELD_ROW_ICON_SIZE),
        )
    }
}

/**
 * Secure DNS: the provider and protection level, whether the site's address was looked up through it, from [facts],
 * and the switch that makes the site an exception to it, which goes into the exceptions of the secure DNS settings
 * (#330). Tapping the first row opens the protection settings, with [onSettings].
 */
@Composable
private fun SecureDnsCard(tab: TabSessionState, facts: ConnectionFacts?, onSettings: () -> Unit) {
    val fenix = components
    val host = remember(tab.content.url) { tab.content.url.toUri().host?.takeIf { it.isNotBlank() } }
    var changes by remember { mutableIntStateOf(0) }
    val dns = remember(changes) { DefaultDohSettingsProvider(fenix.core.engine, fenix.settings) }
    val level = dns.getSelectedProtectionLevel()
    val providerName = dns.getSelectedProvider()?.let { providerNameOf(it) }
    val on = providerName != null && (level == ProtectionLevel.Increased || level == ProtectionLevel.Max)
    var managed by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) { Protection.readChangedPrefs(fenix.core.engine) { managed = it } }
    val domain = rememberSiteDomain(host)

    Column(modifier = Modifier.card()) {
        ShieldRow(
            icon = iconsR.drawable.mozac_ic_globe_24,
            text = stringResource(R.string.preference_doh_title),
            detail = when {
                Protection.SECURE_DNS.isManagedBy(managed) -> stringResource(R.string.dejavu_shield_managed)
                !on -> stringResource(R.string.dejavu_shield_dns_off)
                else -> stringResource(R.string.dejavu_shield_dns_level, providerName.orEmpty(), levelName(level))
            },
            iconTint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            onClick = onSettings,
        )
        facts?.let { DnsLookupRow(it.privateDns) }
        if (on && host != null && domain != null) {
            val managedExceptions = Protection.DNS_EXCEPTIONS.isManagedBy(managed) ||
                Protection.SECURE_DNS.isManagedBy(managed)
            val excluded = isDnsException(host, dns.getExceptions())
            SwitchShieldRow(
                icon = iconsR.drawable.mozac_ic_globe_24,
                text = stringResource(R.string.dejavu_shield_dns_site, domain),
                detail = when {
                    managedExceptions -> stringResource(R.string.dejavu_shield_managed)
                    excluded -> stringResource(R.string.dejavu_shield_dns_site_off)
                    else -> stringResource(R.string.dejavu_shield_dns_site_on, providerName.orEmpty())
                },
                checked = !excluded,
                enabled = !managedExceptions,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                showIcon = false,
                onChange = { useSecureDns ->
                    dns.setExceptions(withDnsException(dns.getExceptions(), host, domain, excluded = !useSecureDns))
                    changes++
                },
                onDisabledClick = onSettings,
            )
        }
    }
}

/**
 * The domain of the site at [host] that a secure DNS exception covers, like "example.com" for "www.example.com", or
 * `null` for no host or an IP address, which needs no DNS. It is the host itself until the domain is known.
 */
@Composable
private fun rememberSiteDomain(host: String?): String? {
    val fenix = components
    var domain by remember(host) { mutableStateOf(host?.takeUnless { isIpAddress(it) }) }
    LaunchedEffect(host) {
        val name = host?.takeUnless { isIpAddress(it) } ?: return@LaunchedEffect
        domain = fenix.publicSuffixList.getPublicSuffixPlusOne(name).await() ?: name
    }
    return domain
}

@Composable
private fun levelName(level: ProtectionLevel): String = stringResource(
    if (level == ProtectionLevel.Max) {
        R.string.preference_doh_max_protection
    } else {
        R.string.preference_doh_increased_protection
    },
)

/** Whether the address of the page's server was looked up over secure DNS, [private], or through the network's. */
@Composable
private fun DnsLookupRow(private: Boolean) {
    ShieldRow(
        icon = if (private) R.drawable.dejavu_ic_shield_24 else R.drawable.dejavu_ic_shield_off_24,
        text = stringResource(if (private) R.string.dejavu_shield_dns_used else R.string.dejavu_shield_dns_not_used),
        detail = stringResource(
            if (private) R.string.dejavu_shield_dns_used_detail else R.string.dejavu_shield_dns_not_used_detail,
        ),
        iconTint = if (private) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
        small = true,
    )
}

private fun providerNameOf(provider: Provider): String = when (provider) {
    is Provider.BuiltIn -> provider.name
    is Provider.Custom -> Uri.parse(provider.url).host ?: provider.url
}

/** The buttons at the end of the shield: clearing the site's cookies and data, when [canClearData], and settings. */
@Composable
private fun ShieldButtons(canClearData: Boolean, onClearData: () -> Unit, onSettings: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        if (canClearData) {
            CardButton(iconsR.drawable.mozac_ic_delete_24, stringResource(R.string.clear_site_data), onClearData)
        }
        CardButton(R.drawable.dejavu_ic_settings_24, stringResource(R.string.dejavu_shield_settings), onSettings)
    }
}

/** Asks before clearing the cookies and data of the site at [host] and the rest of its domain, then [onCleared]. */
@Composable
private fun ClearSiteDataDialog(host: String, onDismiss: () -> Unit, onCleared: () -> Unit) {
    val fenix = components
    var domain by remember { mutableStateOf(host) }
    LaunchedEffect(host) {
        if (host.isNotEmpty() && !isIpAddress(host)) {
            domain = fenix.publicSuffixList.getPublicSuffixPlusOne(host).await() ?: host
        }
    }
    DejavuDialog(
        title = stringResource(R.string.clear_site_data),
        onDismissRequest = onDismiss,
        icon = iconsR.drawable.mozac_ic_delete_24,
        buttons = {
            DejavuDialogButton(
                text = stringResource(R.string.clear_site_data_dialog_negative_button_text),
                onClick = onDismiss,
            )
            DejavuDialogButton(
                text = stringResource(R.string.clear_site_data_dialog_positive_button_text),
                style = DejavuButtonStyle.Danger,
                onClick = {
                    fenix.core.engine.clearData(
                        data = Engine.BrowsingData.select(
                            Engine.BrowsingData.AUTH_SESSIONS,
                            Engine.BrowsingData.ALL_SITE_DATA,
                        ),
                        host = domain,
                    )
                    fenix.settings.pageZoom.clear(fenix.core.store.state, domain)
                    onDismiss()
                    onCleared()
                },
            )
        },
    ) {
        Text(parseHtml(stringResource(R.string.clear_site_data_dialog_description, domain)))
    }
}

/** Opens [chain], the site's certificate first, in Firefox's certificate viewer, in a new tab next to [tab]. */
private fun Components.viewCertificates(tab: TabSessionState, chain: List<X509Certificate>) {
    if (chain.isEmpty()) return
    val query = chain.joinToString("&") { certificate ->
        "cert=" + Uri.encode(Base64.encodeToString(certificate.encoded, Base64.NO_WRAP or Base64.NO_PADDING))
    }
    useCases.tabsUseCases.addTab(
        url = "about:certificate?$query",
        parentId = tab.id,
        contextId = tab.contextId,
        private = tab.content.private,
    )
}

private const val UBLOCK_ORIGIN = "uBlock Origin"
private val SITE_ICON_SIZE = 40.dp
private const val TONE_ALPHA = 0.14f

/** How few days before a certificate stops being valid its date shows as a warning. */
private const val EXPIRY_WARNING_DAYS = 14L
