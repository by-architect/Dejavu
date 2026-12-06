/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mozilla.components.browser.icons.IconRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MissingIconsTest {
    private val icon = IconRequest.Resource("https://example.com/favicon.ico", IconRequest.Resource.Type.FAVICON)
    private val asked = mutableListOf<String>()
    private val given = mutableListOf<String>()
    private var now = 0L

    private fun TestScope.missingIcons(
        parallel: Int = 3,
        findSiteIcon: suspend (String) -> IconRequest.Resource? = { icon },
    ) = MissingIcons(
        findSiteIcon = { site ->
            asked += site
            findSiteIcon(site)
        },
        givePage = { url, _ -> given += url },
        parallel = parallel,
        clock = { now },
        scope = this,
    )

    @Test
    fun `a site is asked once for all its pages, and each page gets the icon`() = runTest {
        val icons = missingIcons()
        val pages = listOf("https://example.com/a", "https://example.com/b?c=d", "https://www.example.org/")

        pages.forEach { launch { icons.fetch(it) } }
        advanceUntilIdle()
        launch { icons.fetch("https://example.com/later") }
        advanceUntilIdle()

        assertEquals(listOf("https://example.com/", "https://www.example.org/"), asked)
        assertEquals(pages.toSet() + "https://example.com/later", given.toSet())
        pages.forEach { assertEquals(IconFetch.Found(icon), icons.stateOf(it)?.value) }
    }

    @Test
    fun `only a few sites are asked at a time, the others wait their turn in order`() = runTest {
        val answers = HashMap<String, CompletableDeferred<IconRequest.Resource?>>()
        var asking = 0
        var mostAsking = 0
        val icons = missingIcons(parallel = 2) { site ->
            asking++
            mostAsking = maxOf(mostAsking, asking)
            try {
                answers.getOrPut(site) { CompletableDeferred() }.await()
            } finally {
                asking--
            }
        }
        val sites = (1..5).map { "https://site$it.example/" }

        sites.forEach { launch { icons.fetch(it + "page") } }
        runCurrent()
        assertEquals(sites.take(2), asked)
        assertEquals(IconFetch.Loading, icons.stateOf(sites[4] + "page")?.value)

        answers.getValue(sites[0]).complete(null)
        runCurrent()
        assertEquals(sites.take(3), asked)

        sites.forEach { answers.getOrPut(it) { CompletableDeferred() }.complete(icon) }
        advanceUntilIdle()
        assertEquals(sites, asked)
        assertEquals(2, mostAsking)
    }

    @Test
    fun `a site whose icons left the screen before its turn is not asked, unless another page still waits`() = runTest {
        val busy = CompletableDeferred<IconRequest.Resource?>()
        val icons = missingIcons(parallel = 1) { site -> if (site == "https://busy.example/") busy.await() else icon }

        launch { icons.fetch("https://busy.example/") }
        val gone = launch { icons.fetch("https://gone.example/") }
        val keptOnce = launch { icons.fetch("https://kept.example/a") }
        launch { icons.fetch("https://kept.example/b") }
        runCurrent()
        gone.cancel()
        keptOnce.cancel()
        busy.complete(icon)
        advanceUntilIdle()

        assertEquals(listOf("https://busy.example/", "https://kept.example/"), asked)
        assertEquals(IconFetch.Found(icon), icons.stateOf("https://kept.example/b")?.value)

        launch { icons.fetch("https://gone.example/") }
        advanceUntilIdle()
        assertEquals("https://gone.example/", asked.last())
        assertEquals(IconFetch.Found(icon), icons.stateOf("https://gone.example/")?.value)
    }

    @Test
    fun `a site without an icon is asked again later, and sooner when it could not be reached`() = runTest {
        var reachable = false
        val icons = missingIcons { if (reachable) null else throw IOException("offline") }
        val page = "https://example.com/a"

        launch { icons.fetch(page) }
        advanceUntilIdle()
        val unreachableUntil = (icons.stateOf(page)?.value as IconFetch.Missing).retryAt
        val unreachableWait = unreachableUntil - now
        now = unreachableUntil - 1
        launch { icons.fetch(page) }
        launch { icons.fetch("https://example.com/b") }
        advanceUntilIdle()
        assertEquals(1, asked.size)
        assertEquals(IconFetch.Missing(unreachableUntil), icons.stateOf("https://example.com/b")?.value)

        now = unreachableUntil
        reachable = true
        launch { icons.fetch(page) }
        advanceUntilIdle()
        assertEquals(2, asked.size)
        val noIconUntil = (icons.stateOf(page)?.value as IconFetch.Missing).retryAt
        assertTrue(noIconUntil - now > unreachableWait)

        now = noIconUntil - 1
        launch { icons.fetch(page) }
        advanceUntilIdle()
        assertEquals(2, asked.size)
        now = noIconUntil
        launch { icons.fetch(page) }
        advanceUntilIdle()
        assertEquals(3, asked.size)
        assertTrue(given.isEmpty())
    }

    @Test
    fun `an error while reading a site leaves its pages without an icon`() = runTest {
        val icons = missingIcons { error("Unexpected page") }

        launch { icons.fetch("https://example.com/") }
        advanceUntilIdle()

        assertTrue(icons.stateOf("https://example.com/")?.value is IconFetch.Missing)
    }

    @Test
    fun `icons of pages not on https are never fetched`() = runTest {
        val icons = missingIcons()

        launch { icons.fetch("http://example.com/") }
        launch { icons.fetch("about:blank") }
        advanceUntilIdle()

        assertNull(icons.stateOf("http://example.com/"))
        assertNull(icons.stateOf("about:blank"))
        assertTrue(asked.isEmpty())
    }
}
