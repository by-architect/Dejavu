/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.discover

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.features.FeatureTour
import org.mozilla.fenix.dejavu.settings.DejavuSettings

/** How far the finger of the tip about a bar's menu swipes the bar. */
internal val MENU_SWIPE = 22.dp

/** The screen a tip shows on. */
internal enum class TipScreen { HOME, PAGE }

/**
 * How much the tips and the orange dots of [NewThing] point out, chosen in the settings, from the mode that shows the
 * most to the one that shows nothing.
 *
 * @property key Stable identifier used to remember the choice.
 * @property label The name of the choice.
 * @property summary What the choice shows, under the Tips entry of the settings while it is chosen.
 */
enum class TipsMode(val key: String, @param:StringRes val label: Int, @param:StringRes val summary: Int) {
    /** Every tip, once, and the orange dots on what updates brought. */
    ALL("all", R.string.dejavu_tips_all, R.string.dejavu_tips_all_summary),

    /**
     * Only what came with an update: the tips about the gestures it brought, see [cameWithUpdate], and the orange dots
     * on the rest. Hide tips on a tip turns to it, and so did turning the tips off before there were modes.
     */
    NEW_FEATURES("new_features", R.string.dejavu_tips_new_features, R.string.dejavu_tips_new_features_summary),

    /** Neither tips nor orange dots. */
    OFF("off", R.string.dejavu_tips_off, R.string.dejavu_tips_off_summary),
    ;

    /** Whether the orange dots show. */
    val showsDots: Boolean
        get() = this != OFF

    /** Whether this mode shows tips that [other] leaves out. */
    fun showsMoreThan(other: TipsMode): Boolean = ordinal < other.ordinal

    companion object {
        /** The mode saved as [key], or `null` for none. */
        fun fromKey(key: String?): TipsMode? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A tip about a gesture that nothing on the screen shows, next to the place it works on. Tips show one at a time, in
 * this order, each once its place is in view, see [Tips].
 *
 * @property key Stable identifier used to remember that the tip was seen.
 * @property text What the tip says, unless its place says otherwise.
 * @property version The version of Dejavu that brought the gesture, like "4.2": with [TipsMode.NEW_FEATURES], the tip
 *   shows only where Dejavu was updated from an older one, see [cameWithUpdate].
 * @property screen The screen the tip shows on.
 */
internal enum class Tip(
    val key: String,
    @param:StringRes val text: Int,
    val version: String,
    val screen: TipScreen = TipScreen.HOME,
) {
    WORKSPACE_NAME("workspace_name", R.string.dejavu_tip_workspace_name, "1.0"),
    NEW_TAB("new_tab", R.string.dejavu_tip_new_tab, "1.0"),
    PIN("pin", R.string.dejavu_tip_pin_new_tab, "1.0"),
    FOLDER("folder", R.string.dejavu_tip_folder, "1.0"),
    CLEAR("clear", R.string.dejavu_tip_clear_unpinned, "3.0"),
    ESSENTIAL_ADD("essential_add", R.string.dejavu_tip_essential_add, "1.0"),
    ESSENTIAL_HOLD("essential_hold", R.string.dejavu_tip_essential_hold, "1.0"),
    WORKSPACES("workspaces", R.string.dejavu_tip_workspaces, "1.0"),
    SPLIT("split", R.string.dejavu_tip_split, "2.1"),
    PAGE_MENU("page_menu", R.string.dejavu_tip_menu_up, "1.0", TipScreen.PAGE),
    // Holding the page count moved from the site's protections to its container in 5.0, so the tip shows again.
    PAGE_COUNT("page_count_container", R.string.dejavu_tip_page_count_container, "5.0", TipScreen.PAGE),
    TAB_BAR_NEW_TAB("tab_bar_new_tab", R.string.dejavu_tip_tab_bar_new_tab, "4.2", TipScreen.PAGE),
}

/** Whether the gesture of this tip came with an update to a Dejavu whose data began with [startVersion]. */
internal fun Tip.cameWithUpdate(startVersion: String): Boolean = FeatureTour.compareVersions(startVersion, version) < 0

/** Whether this tip shows in [mode] to a Dejavu whose data began with [startVersion]. */
internal fun Tip.showsIn(mode: TipsMode, startVersion: String): Boolean = when (mode) {
    TipsMode.ALL -> true
    TipsMode.NEW_FEATURES -> cameWithUpdate(startVersion)
    TipsMode.OFF -> false
}

/** The gesture a ghost finger shows on the place of a tip, over and over while the tip shows. */
internal sealed interface TipGesture {
    data object Tap : TipGesture

    data object Hold : TipGesture

    /** Holding, then dragging [dy] down, or up when negative, or up to the top of the screen when [toTop]. */
    data class Drag(val dy: Dp = 0.dp, val toTop: Boolean = false) : TipGesture

    /** A swipe of [dx] and [dy], over the page next to the place when [overPage], rather than on the place itself. */
    data class Swipe(val dx: Dp = 0.dp, val dy: Dp = 0.dp, val overPage: Boolean = false) : TipGesture
}

/**
 * The place a tip points at, as it was laid out last.
 *
 * @property text What the tip says there.
 * @property at Where across the place the finger touches it, from 0 at its left to 1 at its right.
 * @property bounds The part of the place that shows, in the window.
 * @property drawsItself Whether the place draws its ring and finger itself, rather than the screen's [TipHost].
 */
internal class TipTarget(
    val tip: Tip,
    val gesture: TipGesture,
    @param:StringRes val text: Int,
    val at: Float,
    val bounds: Rect,
    private val width: Int,
    private val height: Int,
    val drawsItself: Boolean,
) {
    /** Whether the place shows nearly whole, rather than cut off by the edge of a list or of the screen. */
    val inView: Boolean
        get() = !bounds.isEmpty && bounds.width >= width * IN_VIEW_SHARE && bounds.height >= height * IN_VIEW_SHARE
}

/**
 * The tips about gestures nothing on the screen shows. Places that a tip points at say so with `tipTarget`, and each
 * screen's [TipHost] shows the first tip not seen yet whose place is in view, after the screen has stayed still for a
 * moment. A tip counts as seen once it closes: by Got it, by a touch anywhere else, or because the user did what it
 * tells, which [done] reports also while it is not showing. The settings choose which tips show, see [TipsMode].
 */
internal object Tips {
    private val targets = mutableStateMapOf<Any, TipTarget>()

    // The tips closed since Dejavu started, which wait to be among the seen ones.
    private val closed = mutableStateListOf<Tip>()
    private var closedAt = 0L

    /** The tip showing now, or `null`. */
    var shown by mutableStateOf<Tip?>(null)
        private set

    /** The place of [owner] for [tip], laid out at [coordinates]. */
    @Suppress("LongParameterList")
    fun place(
        owner: Any,
        tip: Tip,
        gesture: TipGesture,
        @StringRes text: Int,
        at: Float,
        drawsItself: Boolean,
        coordinates: LayoutCoordinates,
    ) {
        val target = TipTarget(
            tip = tip,
            gesture = gesture,
            text = text,
            at = at,
            bounds = coordinates.boundsInWindow(),
            width = coordinates.size.width,
            height = coordinates.size.height,
            drawsItself = drawsItself,
        )
        place(owner, target)
    }

    /** The place of [owner], as [target] has it. */
    fun place(owner: Any, target: TipTarget) {
        val old = targets[owner]
        if (old == null || old.bounds != target.bounds || old.tip != target.tip || old.text != target.text) {
            targets[owner] = target
        }
    }

    /** Forgets the place of [owner], which left the screen. */
    fun remove(owner: Any) {
        targets.remove(owner)
    }

    /** The place of [tip] that is in view, if any. */
    fun targetOf(tip: Tip): TipTarget? = targets.values.firstOrNull { it.tip == tip && it.inView }

    /**
     * The tip to show on [screen], of the ones that [shows] lets through, where the tips with keys among [seen] were
     * seen: the one showing, while its place stays in view, or else the first one due whose place is in view.
     */
    fun pick(screen: TipScreen, seen: Set<String>, shows: (Tip) -> Boolean = { true }): Tip? {
        fun unseen(tip: Tip) = tip.key !in seen && tip !in closed
        fun due(tip: Tip) = tip.screen == screen && unseen(tip) && shows(tip) && targetOf(tip) != null
        return shown?.takeIf(::due) ?: Tip.entries.firstOrNull(::due)
    }

    /** Shows [tip], or none. */
    fun show(tip: Tip?) {
        shown = tip
    }

    /** Hides the tip showing on [screen] without counting it as seen, as when the screen gets busy. */
    fun hide(screen: TipScreen) {
        if (shown?.screen == screen) shown = null
    }

    /** How long the next tip still waits after the last one closed, so tips do not come one right after another. */
    fun pauseLeft(): Long = (closedAt + NEXT_TIP_PAUSE_MS - SystemClock.uptimeMillis()).coerceAtLeast(0L)

    /** Hides [tip], closed before it could be read, for a while; it shows again later. */
    fun putOff(tip: Tip) {
        if (shown != tip) return
        shown = null
        closedAt = SystemClock.uptimeMillis()
    }

    /** Counts [tip] as seen, as when the user did what it tells or closed it, and closes it if it shows. */
    fun done(tip: Tip) {
        DejavuSettings.peek()?.markTipSeen(tip.key)
        if (tip !in closed) closed.add(tip)
        if (shown == tip) {
            shown = null
            closedAt = SystemClock.uptimeMillis()
        }
    }

    /** Chooses [mode]; a mode that shows more tips than the last one shows each of them once more. */
    fun setMode(settings: DejavuSettings, mode: TipsMode) {
        if (mode.showsMoreThan(settings.tipsMode.value)) closed.clear()
        settings.setTipsMode(mode)
        if (mode == TipsMode.OFF) shown = null
    }

    /**
     * Hides the tips, as Hide tips on a tip does: every tip there is counts as seen, and from then on only updates
     * bring tips, about what they bring, see [TipsMode.NEW_FEATURES].
     */
    fun hideAll(settings: DejavuSettings) {
        settings.markTipsSeen(Tip.entries.map { it.key })
        if (settings.tipsMode.value == TipsMode.ALL) settings.setTipsMode(TipsMode.NEW_FEATURES)
        if (shown != null) {
            shown = null
            closedAt = SystemClock.uptimeMillis()
        }
    }

    /**
     * Makes [preference] the choice of the [TipsMode]: its summary tells the chosen one while [owner] shows, and
     * tapping it asks for another.
     */
    fun bindChoice(preference: Preference, owner: LifecycleOwner) {
        val settings = DejavuSettings.get(preference.context)
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.tipsMode.collect { preference.summary = preference.context.getString(it.summary) }
            }
        }
        preference.setOnPreferenceClickListener {
            askMode(preference.context, settings)
            true
        }
    }

    private fun askMode(context: Context, settings: DejavuSettings) {
        val modes = TipsMode.entries
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dejavu_settings_tips)
            .setSingleChoiceItems(
                modes.map { context.getString(it.label) }.toTypedArray(),
                modes.indexOf(settings.tipsMode.value),
            ) { dialog, which ->
                dialog.dismiss()
                setMode(settings, modes[which])
            }
            .setNegativeButton(R.string.dejavu_cancel, null)
            .show()
    }

    private const val NEXT_TIP_PAUSE_MS = 6_000L
}

// How much of a place has to show for its tip to point at it.
private const val IN_VIEW_SHARE = 0.9f
