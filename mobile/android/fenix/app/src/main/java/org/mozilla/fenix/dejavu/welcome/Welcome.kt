/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.welcome

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import mozilla.components.browser.icons.IconRequest
import org.mozilla.fenix.NavGraphDirections
import org.mozilla.fenix.R
import org.mozilla.fenix.components.accounts.FenixFxAEntryPoint
import org.mozilla.fenix.dejavu.features.FeatureTour
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.settings.dejavuSettings
import org.mozilla.fenix.dejavu.workspaces.StarterWorkspaces
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpapers
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.ext.hideToolbar
import org.mozilla.fenix.theme.FirefoxTheme

/**
 * The welcome pages a fresh install of Dejavu starts with: a few choices to set Dejavu up, each kept as soon as it is
 * made. An update from a Dejavu without them shows them once, with the choices made before. About opens them again.
 */
object Welcome {
    /** The version of Dejavu the welcome pages came with. */
    private const val FIRST_VERSION = "3.0"

    private var openedAtStart = false

    /**
     * Whether the welcome pages are due, until they were [seen]: on a fresh install, and after an update from a version
     * older than [FIRST_VERSION]. [whatsNewSeen] is the version whose news the user saw last, see
     * [DejavuSettings.whatsNewSeen]; versions before 2.0 kept none.
     */
    fun isDue(seen: Boolean, updated: Boolean, whatsNewSeen: String?): Boolean =
        !seen && (!updated || whatsNewSeen == null || FeatureTour.compareVersions(whatsNewSeen, FIRST_VERSION) < 0)

    /**
     * Gives a fresh Dejavu the examples it starts with, see [StarterWorkspaces], and its workspaces their first look:
     * the wallpapers they start with, white or, in the dark theme, black, while they still have the colors they started
     * with and no wallpaper. The workspaces are saved first, so the wallpapers stay with them.
     */
    fun giveFirstLook(context: Context, repository: WorkspaceRepository, wallpapers: WorkspaceWallpapers) {
        repository.giveStarters(
            workName = context.getString(R.string.dejavu_container_work),
            folderName = context.getString(R.string.dejavu_starter_folder),
        )
        // Fetched while the welcome pages show, so the home screen has them once they close.
        loadStarterIcons(context, repository)
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val looks = StarterWorkspaces.firstWallpapers(repository.state.value, dark)
        if (looks.isEmpty()) return
        repository.save()
        val screen = context.resources.displayMetrics
        wallpapers.giveFirstWallpapers(looks, screen.widthPixels, screen.heightPixels)
    }

    /**
     * Fetches the icons of the examples still there from their sites, so they show before the pages were opened. Icons
     * fetched before come from the icon cache, so this runs at every start, until a fetch got through.
     */
    fun loadStarterIcons(context: Context, repository: WorkspaceRepository) {
        val state = repository.state.value
        val urls = state.pins.filter { it.id in state.starters }.mapNotNull { it.url }.toSet()
        if (urls.isEmpty()) return
        val icons = context.components.core.icons
        (StarterWorkspaces.Essentials + StarterWorkspaces.Tools).filter { it.url in urls }.forEach { site ->
            val icon = IconRequest.Resource(url = site.icon, type = IconRequest.Resource.Type.FAVICON)
            icons.loadIcon(IconRequest(url = site.url, resources = listOf(icon)))
        }
    }

    /**
     * Opens the welcome pages when the home screen first shows while the app runs, so that leaving them with Back keeps
     * them away until the next start.
     */
    fun openAtStart(navController: NavController) {
        if (openedAtStart) return
        openedAtStart = true
        open(navController)
    }

    /** Opens the welcome pages, which fade in over the screen shown. */
    fun open(navController: NavController) {
        navController.navigate(
            R.id.dejavu_welcome_graph,
            null,
            navOptions {
                anim {
                    enter = R.anim.fade_in
                    exit = R.anim.fade_out
                    popEnter = R.anim.fade_in
                    popExit = R.anim.fade_out
                }
            },
        )
    }
}

/**
 * Shows the welcome pages. The page shown is kept when the app is recreated, as it is when the theme changes on one of
 * them. Back goes to the page before, and leaves from the first one.
 */
class DejavuWelcomeFragment : Fragment() {
    private var page by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt(KEY_PAGE) ?: 0
        requireActivity().onBackPressedDispatcher.addCallback(this) {
            if (page > 0) {
                page--
            } else {
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                FirefoxTheme {
                    WelcomeFlow(page = page, onPage = { page = it }, onDone = ::finish)
                }
            }
        }

    override fun onResume() {
        super.onResume()
        hideToolbar()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
    }

    /** Leaves the welcome pages, for the account's sign-in when [signIn]. */
    private fun finish(signIn: Boolean) {
        val settings = dejavuSettings()
        settings.setWelcomeSeen(true)
        val navController = findNavController()
        navController.popBackStack(R.id.dejavu_welcome_graph, true)
        if (signIn) {
            navController.navigate(
                NavGraphDirections.actionGlobalTurnOnSync(entrypoint = FenixFxAEntryPoint.NewUserOnboarding),
            )
        }
    }

    private companion object {
        const val KEY_PAGE = "page"
    }
}
