/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.welcome

import android.content.Context
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.dejavu.workspaces.WallpaperArt
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.dejavu.workspaces.WorkspaceTheme
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpaper
import org.mozilla.fenix.dejavu.workspaces.WorkspaceWallpapers
import org.mozilla.fenix.utils.Settings
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class WelcomeTest {
    private fun newWallpapers(): WorkspaceWallpapers =
        WorkspaceWallpapers::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    private fun newRepository(): WorkspaceRepository =
        WorkspaceRepository::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(testContext)

    @Test
    fun `the welcome pages are due on a fresh install and after an update from before 3_0, until they were seen`() {
        assertTrue(Welcome.isDue(seen = false, updated = false, whatsNewSeen = null))
        assertFalse(Welcome.isDue(seen = true, updated = false, whatsNewSeen = null))
        assertTrue(Welcome.isDue(seen = false, updated = true, whatsNewSeen = "2.0"))
        assertTrue(Welcome.isDue(seen = false, updated = true, whatsNewSeen = null))
        assertFalse(Welcome.isDue(seen = true, updated = true, whatsNewSeen = "2.0"))
    }

    @Test
    fun `an update from 3_0 on never shows the welcome pages`() {
        assertFalse(Welcome.isDue(seen = false, updated = true, whatsNewSeen = "3.0"))
        assertFalse(Welcome.isDue(seen = false, updated = true, whatsNewSeen = "3.1"))
    }

    @Test
    fun `a drawn wallpaper is told apart from a photo by the name of its picture`() {
        assertEquals(WallpaperArt.DUSK, WallpaperArt.of(WorkspaceWallpaper("art-dusk-1234.jpg")))
        assertNull(WallpaperArt.of(WorkspaceWallpaper("1234.jpg")))
        assertNull(WallpaperArt.of(null))
    }

    @Test
    fun `every drawn wallpaper is drawn at the size asked`() {
        WallpaperArt.entries.forEach { art ->
            val picture = art.draw(36, 80)

            assertEquals(36, picture.width)
            assertEquals(80, picture.height)
        }
    }

    @Test
    fun `a fresh install gets Work next to Home, both with the blurred white wallpaper in its light look`() {
        val repository = newRepository()
        val wallpapers = newWallpapers()
        val home = repository.state.value.workspaces.single()

        Welcome.giveFirstLook(testContext, repository, wallpapers)

        val workspaces = repository.state.value.workspaces
        assertEquals(home.id, workspaces.first().id)
        assertEquals(2, workspaces.size)
        val homeWallpaper = waitForWallpaper(wallpapers, home.id)
        val workWallpaper = waitForWallpaper(wallpapers, workspaces.last().id)
        assertEquals(WallpaperArt.WHITE, WallpaperArt.of(homeWallpaper))
        assertEquals(WallpaperArt.WHITE, WallpaperArt.of(workWallpaper))
        assertTrue(homeWallpaper!!.lightLook)
        assertTrue(workWallpaper!!.lightLook)
        assertNull(home.theme)
        assertNull(workspaces.last().theme)
    }

    @Test
    @Config(qualifiers = "night")
    fun `a fresh install in the dark theme starts with the blurred black wallpaper in its dark look`() {
        val repository = newRepository()
        val wallpapers = newWallpapers()
        val home = repository.state.value.workspaces.single()

        Welcome.giveFirstLook(testContext, repository, wallpapers)

        val workspaces = repository.state.value.workspaces
        val homeWallpaper = waitForWallpaper(wallpapers, home.id)
        assertEquals(WallpaperArt.BLACK, WallpaperArt.of(homeWallpaper))
        assertEquals(WallpaperArt.BLACK, WallpaperArt.of(waitForWallpaper(wallpapers, workspaces.last().id)))
        assertFalse(homeWallpaper!!.lightLook)
        assertNull(home.theme)
        assertNull(workspaces.last().theme)
    }

    @Test
    fun `a workspace that has a wallpaper keeps it`() {
        val repository = newRepository()
        val wallpapers = newWallpapers()
        val workspace = repository.state.value.workspaces.single()
        val mine = WorkspaceWallpaper("mine.jpg")
        wallpapers.set(workspace.id, mine)

        wallpapers.giveFirstWallpapers(mapOf(workspace.id to WallpaperArt.GOLD), screenWidth = 36, screenHeight = 80)
        Thread.sleep(WAIT_STEP_MS * 4)

        assertEquals(mine, wallpapers.wallpapers.value[workspace.id])
    }

    @Test
    fun `the pages show a wallpaper given meanwhile, unless another one was picked there`() {
        val repository = newRepository()
        val wallpapers = newWallpapers()
        val workspace = repository.state.value.workspaces.first()
        val gold = WorkspaceWallpaper("art-gold-1.jpg")
        val look = WelcomeLook(repository, wallpapers, workspace.id, workspace.theme, wallpaper = null)

        look.follow(gold)
        look.save()

        assertEquals(gold, look.wallpaper)
        assertNull(wallpapers.wallpapers.value[workspace.id])

        val picked = WorkspaceWallpaper("art-sky-2.jpg")
        look.showWallpaper(picked)
        look.follow(WorkspaceWallpaper("art-gold-3.jpg"))

        assertEquals(picked, look.wallpaper)
    }

    private fun waitForWallpaper(wallpapers: WorkspaceWallpapers, workspaceId: String): WorkspaceWallpaper? {
        repeat(WAIT_STEPS) {
            wallpapers.wallpapers.value[workspaceId]?.let { return it }
            Thread.sleep(WAIT_STEP_MS)
        }
        return wallpapers.wallpapers.value[workspaceId]
    }

    @Test
    fun `a wallpaper gives the workspace its colors, colors take its place, and both are kept only once saved`() {
        val repository = newRepository()
        val wallpapers = newWallpapers()
        val workspace = repository.state.value.workspaces.first()
        val look = WelcomeLook(repository, wallpapers, workspace.id, workspace.theme, wallpaper = null)
        val colors = listOf(0xFF112233.toInt(), 0xFF445566.toInt())

        look.showWallpaper(WorkspaceWallpaper("art-dusk-1.jpg", colors = colors))

        assertEquals(colors, look.theme?.colors)
        assertNull(wallpapers.wallpapers.value[workspace.id])

        look.save()

        assertEquals("art-dusk-1.jpg", wallpapers.wallpapers.value[workspace.id]?.file)
        assertEquals(colors, repository.state.value.workspaces.first { it.id == workspace.id }.theme?.colors)

        look.showTheme(WorkspaceTheme.Gold)
        look.save()

        assertNull(look.wallpaper)
        assertNull(wallpapers.wallpapers.value[workspace.id])
        assertEquals(WorkspaceTheme.Gold, repository.state.value.workspaces.first { it.id == workspace.id }.theme)
    }

    @Test
    fun `the welcome theme picker remembers pure black separately from dark`() {
        val settings = Settings(testContext)
        assertTrue(ThemeChoice.OLED in ThemeChoice.available)
        ThemeChoice.OLED.applyTo(settings)
        assertEquals(ThemeChoice.OLED, ThemeChoice.of(settings))
        assertFalse(settings.shouldUseDarkTheme)
        assertFalse(settings.shouldFollowDeviceTheme)

        for (choice in listOf(ThemeChoice.DARK, ThemeChoice.LIGHT, ThemeChoice.DEVICE)) {
            ThemeChoice.OLED.applyTo(settings)
            choice.applyTo(settings)
            assertEquals(choice, ThemeChoice.of(settings))
            assertFalse(settings.shouldUseOledTheme)
        }
    }

    @Test
    fun `the tab bar choice shows the tab bar above or below pages, or hides it and keeps its place`() {
        val settings = Settings(testContext)

        TabBarChoice.TOP.applyTo(settings)
        assertTrue(settings.isTabStripEnabled)
        assertFalse(settings.shouldUseBottomTabStrip)
        assertEquals(TabBarChoice.TOP, TabBarChoice.of(settings))

        TabBarChoice.BOTTOM.applyTo(settings)
        assertTrue(settings.isTabStripEnabled)
        assertTrue(settings.shouldUseBottomTabStrip)
        assertEquals(TabBarChoice.BOTTOM, TabBarChoice.of(settings))

        TabBarChoice.NONE.applyTo(settings)
        assertFalse(settings.isTabStripEnabled)
        assertTrue(settings.shouldUseBottomTabStrip)
        assertEquals(TabBarChoice.NONE, TabBarChoice.of(settings))
    }

    private companion object {
        const val WAIT_STEPS = 100
        const val WAIT_STEP_MS = 50L
    }
}
