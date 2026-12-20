/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.discover

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.StrictMode
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.features.FeatureTour
import org.mozilla.fenix.dejavu.features.dataStartVersion
import org.mozilla.fenix.dejavu.menu.MoreMenuEntry
import org.mozilla.fenix.dejavu.menu.MoreMenuItem
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.utils.isLargeScreenSize

/**
 * What the versions of Dejavu brought, marked with an orange dot until the user looked at it: on the thing itself, and
 * on every step that leads to it, from the settings button of the home screen and the menu through the settings. What
 * a tip can show instead is a [Tip], with its version too; the dots are for the rest. With the tips off, the dots go
 * too, see [TipsMode].
 *
 * Only an update brings new things: a thing is new to a Dejavu whose data began with a version before the one that
 * brought it, so a fresh install has none, and an update has the ones of the versions it went past.
 *
 * @property key Stable identifier used to remember that the user looked at it.
 * @property version The version that brought it, like "4.1".
 * @property inSettings Whether it is found through the settings.
 * @property largeScreens Whether it only does something on large screens, like tablets, the only ones it is new on.
 */
internal enum class NewThing(
    val key: String,
    val version: String,
    val inSettings: Boolean = true,
    val largeScreens: Boolean = false,
) {
    /** The app icons, in Customize. */
    APP_ICON("app_icon", "4.0"),

    /** The accent color, in Customize. */
    ACCENT_COLOR("accent_color", "4.0"),

    /** The styles of icons, in Customize. */
    ICON_STYLE("icon_style", "4.0"),

    /** The switches that turn the animations off, in Customize. */
    ANIMATIONS("animations", "4.0"),

    /** The Full screen button for the menu and the bars, found in the menu's settings. */
    FULL_SCREEN("full_screen", "4.0"),

    /** The full page screenshot button for the menu and the bars, found in the menu's settings. */
    SCREENSHOT("screenshot", "4.0"),

    /** The essentials hidden on this phone, under Tabs, workspaces and containers. */
    ESSENTIALS("essentials", "4.0"),

    /** When unlocked workspaces lock again, under Privacy and security. */
    WORKSPACE_LOCK("workspace_lock", "4.0"),

    /** The private browsing settings, back under Privacy and security: the lock of private tabs, and screenshots. */
    PRIVATE_BROWSING("private_browsing", "4.0"),

    /**
     * Lock this workspace and Don't save history, in the dialog that edits a workspace, the private one too, found
     * through the menu of each workspace on the home screen rather than in the settings.
     */
    WORKSPACE_PRIVACY("workspace_privacy", "4.0", inSettings = false),

    /** The keys of the shortcuts for a hardware keyboard, in Customize. */
    KEYBOARD_SHORTCUTS("keyboard_shortcuts", "4.1"),

    /** The tab sidebar and its look, in Customize's bars. */
    TAB_SIDEBAR("tab_sidebar", "4.1", largeScreens = true),

    /** The colors that run through the address bar while a page loads, in Customize. */
    LOADING_COLORS("loading_colors", "4.2"),

    /** The switch that matches the bars to the page's color, or keeps their own, in Customize's bars. */
    MATCH_PAGE_COLOR("match_page_color", "4.2"),

    /** What swiping a tab right and left does, in Customize's tab actions. */
    SWIPE_ACTIONS("swipe_actions", "4.2"),

    /** The switch for the screen's fastest refresh rate as pages scroll, among the animations in Customize. */
    HIGH_REFRESH_RATE("high_refresh_rate", "5.0"),
    ADD_TO_HOME_SCREEN("add_to_home_screen", "5.0"),
    DESKTOP_MODE("desktop_mode_memory", "5.0"),
    BLACK_ICON("black_icon", "5.0"),
    ESSENTIAL_NAMES("essential_names", "5.0"),
    HOME_MEDIA_PLAYER("home_media_player", "5.0"),
    SHARE_ACTION("share_action", "5.0"),
    EXTERNAL_LINK_ASK("external_link_ask", "5.0"),
    BACKUP("backup", "5.0"),
    BROWSER_IMPORT("browser_import", "5.0"),
    STARTPAGE("startpage", "5.0"),
    PRIVATE_TAB("private_tab", "5.0", inSettings = false),
    ADD_WORKSPACE("add_workspace", "5.0", inSettings = false),

    /**
     * The new chapters of What's new, on top of the settings, which show what has no dot of its own, see
     * [org.mozilla.fenix.dejavu.features.FeatureTour]. A version that adds a chapter gives it its key and version.
     */
    WHATS_NEW("whats_new_4_1", "4.1"),
    ;

    companion object {
        val APP_ICONS = setOf(APP_ICON, BLACK_ICON)

        /** The new buttons for the menu and the bars, which wait in the menu's settings. */
        val MENU_BUTTONS = setOf(FULL_SCREEN, SCREENSHOT, ADD_TO_HOME_SCREEN, DESKTOP_MODE)

        /** The new things found in Customize's bars. */
        val BARS = setOf(TAB_SIDEBAR, MATCH_PAGE_COLOR, HOME_MEDIA_PLAYER)
        val TAB_ACTIONS = setOf(SWIPE_ACTIONS, SHARE_ACTION)
        val TABS_WORKSPACE_ENTRIES = listOf(
            R.string.pref_key_dejavu_essentials to ESSENTIALS,
            R.string.pref_key_dejavu_external_links to EXTERNAL_LINK_ASK,
            R.string.pref_key_dejavu_tabs_import_export to BROWSER_IMPORT,
            R.string.pref_key_dejavu_backup to BACKUP,
        )

        val CUSTOMIZE_SCREEN = APP_ICONS + setOf(
            ACCENT_COLOR,
            ICON_STYLE,
            ANIMATIONS,
            LOADING_COLORS,
            HIGH_REFRESH_RATE,
            ESSENTIAL_NAMES,
        )

        /** The new things found in Customize. */
        val CUSTOMIZE = CUSTOMIZE_SCREEN + KEYBOARD_SHORTCUTS + MENU_BUTTONS + BARS + TAB_ACTIONS

        /**
         * The entries of the Settings screen that lead to new things, by the key of their setting, with the things each
         * leads to. On wide windows Customize's bars, the tab actions and the menu's settings are entries of their
         * categories too, see [org.mozilla.fenix.dejavu.settings.SettingsCategories].
         */
        val SETTINGS_ENTRIES: List<Pair<Int, Set<NewThing>>> = listOf(
            R.string.pref_key_dejavu_whats_new to setOf(WHATS_NEW),
            R.string.pref_key_customize to CUSTOMIZE,
            R.string.pref_key_dejavu_tabs_workspaces to TABS_WORKSPACE_ENTRIES.map { it.second }.toSet(),
            R.string.pref_key_dejavu_external_links to setOf(EXTERNAL_LINK_ASK),
            R.string.pref_key_search_settings to setOf(STARTPAGE),
            R.string.pref_key_dejavu_workspace_lock to setOf(WORKSPACE_LOCK),
            R.string.pref_key_private_browsing to setOf(PRIVATE_BROWSING),
            R.string.pref_key_dejavu_bars to BARS,
            R.string.pref_key_dejavu_tab_actions to TAB_ACTIONS,
            R.string.pref_key_dejavu_more_menu to MENU_BUTTONS,
        )

        /** The new things the entry of the Settings screen with the key [key] leads to, see [SETTINGS_ENTRIES]. */
        fun ledToBy(@StringRes key: Int): Set<NewThing> =
            SETTINGS_ENTRIES.firstOrNull { it.first == key }?.second.orEmpty()
    }
}

/**
 * Whether this thing can be new to a Dejavu whose data began with [startVersion]: that version is older than the one
 * that brought it, and the screen, large when [largeScreen], is one it does something on.
 */
internal fun NewThing.cameWithUpdate(startVersion: String, largeScreen: Boolean): Boolean =
    FeatureTour.compareVersions(startVersion, version) < 0 && (!largeScreens || largeScreen)

/** Which [NewThing]s the user has not looked at yet, see [NewThing]. */
internal object NewThings {
    /** Whether [thing] is new to this Dejavu, see [NewThing], and the user has not looked at it yet. */
    fun isNew(context: Context, thing: NewThing): Boolean {
        val settings = settings(context)
        return settings.tipsMode.value.showsDots && isNew(context, thing, settings.seenNewThings.value)
    }

    /**
     * The [NewThing]s whose orange dots show in [mode]: the ones new to this Dejavu that the user has not looked at, of
     * the ones whose keys are in [seen], or none while the mode shows no dots.
     */
    fun unseen(context: Context, seen: Set<String>, mode: TipsMode): Set<NewThing> {
        if (!mode.showsDots) return emptySet()
        val start = context.dataStartVersion()
        val large = context.isLargeScreenSize()
        return NewThing.entries.filterTo(mutableSetOf()) { it.key !in seen && it.cameWithUpdate(start, large) }
    }

    /** Remembers that the user looked at [thing], which loses its dot everywhere. */
    fun seen(context: Context, thing: NewThing) = settings(context).markNewThingSeen(thing.key)

    /** Shows the orange dot after the title of [preference] while [thing] is new, the way to it or the thing itself. */
    fun mark(preference: Preference, thing: NewThing) = markAny(preference, setOf(thing))

    /** Shows the orange dot after the title of [preference] while any of [things] is new, the way to them. */
    fun markAny(preference: Preference, things: Set<NewThing>) {
        val settings = settings(preference.context)
        val seen = settings.seenNewThings.value
        preference.showNewDot(settings.tipsMode.value.showsDots && things.any { isNew(preference.context, it, seen) })
    }

    /**
     * Shows the orange dot after the title of [preference] while any of [things] is new, and takes it away as soon as
     * the user looked at them, also on a screen further on that closes only after [owner] showed again.
     */
    fun follow(preference: Preference, things: Set<NewThing>, owner: LifecycleOwner) {
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val settings = settings(preference.context)
                combine(settings.seenNewThings, settings.tipsMode) { seen, mode ->
                    mode.showsDots && things.any { isNew(preference.context, it, seen) }
                }.collect { show -> preference.showNewDot(show) }
            }
        }
    }

    private fun isNew(context: Context, thing: NewThing, seen: Set<String>): Boolean =
        thing.key !in seen && thing.cameWithUpdate(context.dataStartVersion(), context.isLargeScreenSize())

    private fun settings(context: Context): DejavuSettings =
        context.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) { DejavuSettings.get(context) }
}

/**
 * The [NewThing]s new to this Dejavu that the user has not looked at yet, following as they look, and none while the
 * tips are off, see [NewThings.unseen].
 */
@Composable
internal fun rememberUnseenNewThings(): Set<NewThing> {
    val context = LocalContext.current
    val settings = remember {
        context.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) { DejavuSettings.get(context) }
    }
    val seen by settings.seenNewThings.collectAsState()
    val mode by settings.tipsMode.collectAsState()
    return remember(seen, mode) { NewThings.unseen(context, seen, mode) }
}

@Composable
internal fun rememberNewUntilExit(thing: NewThing): Boolean {
    val context = LocalContext.current
    val isNew = thing in rememberUnseenNewThings()
    if (isNew) {
        DisposableEffect(thing) {
            onDispose { NewThings.seen(context, thing) }
        }
    }
    return isNew
}

internal val MoreMenuItem.newThing: NewThing?
    get() = when (this) {
        MoreMenuItem.FULL_SCREEN -> NewThing.FULL_SCREEN
        MoreMenuItem.SCREENSHOT -> NewThing.SCREENSHOT
        MoreMenuItem.ADD_TO_HOME_SCREEN -> NewThing.ADD_TO_HOME_SCREEN
        MoreMenuItem.DESKTOP_SITE -> NewThing.DESKTOP_MODE
        else -> null
    }

/** Whether this button is new or [leadsToSettings] while something there is new. */
internal fun MoreMenuEntry.isNewAmong(unseen: Set<NewThing>, leadsToSettings: Boolean = true): Boolean {
    val item = (this as? MoreMenuEntry.BuiltIn)?.item ?: return false
    return if (item == MoreMenuItem.SETTINGS) leadsToSettings && unseen.inSettings() else item.newThing in unseen
}

/** Whether any of these new things is found in the settings. */
internal fun Set<NewThing>.inSettings(): Boolean = any { it.inSettings }

/**
 * Puts the orange dot on the top end corner of this, [inset] from its edges, while [show], which screen readers read
 * out as "New".
 */
@Composable
internal fun Modifier.newDot(show: Boolean, inset: Dp = DOT_INSET): Modifier {
    if (!show) return this
    val label = stringResource(R.string.dejavu_new)
    val color = colorResource(R.color.dejavu_new_dot)
    val halo = MaterialTheme.colorScheme.surface
    return semantics { stateDescription = label }
        .drawWithContent {
            drawContent()
            val center = Offset(size.width - inset.toPx(), inset.toPx())
            drawCircle(halo, (DOT_RADIUS + DOT_HALO).toPx(), center)
            drawCircle(color, DOT_RADIUS.toPx(), center)
        }
}

/** Puts the orange dot after this text, in room it keeps for it at its end, while [show]. */
@Composable
internal fun Modifier.newDotAfterText(show: Boolean): Modifier =
    if (show) newDot(true, inset = TEXT_DOT_INSET).padding(end = TEXT_DOT_ROOM) else this

/**
 * Shows the orange dot after this preference's title, or takes it away. Screen readers read the dot as "New", which
 * the title holds under it.
 */
internal fun Preference.showNewDot(show: Boolean) {
    val current = title ?: return
    val plain = (current as? Spanned)?.let { spanned ->
        spanned.getSpans(0, spanned.length, NewDotSpan::class.java).firstOrNull()
            ?.let { spanned.subSequence(0, spanned.getSpanStart(it)) }
    } ?: current
    if (!show) {
        if (plain !== current) title = plain
        return
    }
    if (plain !== current) return
    title = plain.withNewDot(context)
}

internal fun CharSequence.withNewDot(context: Context): CharSequence {
    val metrics = context.resources.displayMetrics
    val dot = NewDotSpan(
        color = ContextCompat.getColor(context, R.color.dejavu_new_dot),
        radius = DOT_RADIUS.value * metrics.density,
        gap = DOT_GAP.value * metrics.density,
    )
    val word = " " + context.getString(R.string.dejavu_new)
    return SpannableStringBuilder(this).append(word, dot, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

/** Draws the orange dot, [gap] after the text before it, in place of the text it covers, which screen readers read. */
private class NewDotSpan(
    private val color: Int,
    private val radius: Float,
    private val gap: Float,
) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.let { paint.getFontMetricsInt(it) }
        return (gap + radius * 2).roundToInt()
    }

    @Suppress("LongParameterList")
    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val textColor = paint.color
        paint.color = color
        val metrics = paint.fontMetrics
        canvas.drawCircle(x + gap + radius, y + (metrics.ascent + metrics.descent) / 2, radius, paint)
        paint.color = textColor
    }
}

private val DOT_RADIUS = 4.dp
private val DOT_HALO = 1.5.dp
private val DOT_INSET = 6.dp
private val DOT_GAP = 8.dp
private val TEXT_DOT_INSET = 4.dp
private val TEXT_DOT_ROOM = 14.dp
