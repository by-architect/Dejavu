/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import java.io.IOException
import java.time.YearMonth
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.fenix.R
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class CoffeeGoalViewTest {
    private val month = YearMonth.of(2026, 12)

    @Test
    fun `the app asks GitHub for the public total without cookies or redirects`() {
        val client =
            object : Client() {
                override fun fetch(request: Request): Response {
                    assertEquals(
                        "https://raw.githubusercontent.com/by-architect/Dejavu/coffee-goal/coffee.json",
                        request.url,
                    )
                    assertEquals(Request.CookiePolicy.OMIT, request.cookiePolicy)
                    assertEquals(Request.Redirect.MANUAL, request.redirect)
                    assertFalse(request.useCaches)
                    assertTrue(request.private)
                    val json = """{"month":"2026-12","usdCents":2500}"""
                    return Response(request.url, 200, MutableHeaders(), Response.Body(json.byteInputStream()))
                }
            }
        assertEquals(CoffeeMonth(month, 2500), fetchCoffeeMonth(client, month))
        assertNull(fetchCoffeeMonth(client, month.plusMonths(1)))
    }

    private fun fetch(json: String?, status: Int = 200): CoffeeMonth? {
        val client =
            object : Client() {
                override fun fetch(request: Request): Response {
                    if (json == null) throw IOException("offline")
                    return Response(request.url, status, MutableHeaders(), Response.Body(json.byteInputStream()))
                }
            }
        return fetchCoffeeMonth(client, month)
    }

    @Test
    fun `only public names are read and an empty list is different from an old snapshot`() {
        val data =
            """{"month":"2026-12","usdCents":3000,"supporters":[" Ada ","ada","Emre",null,
            {"support_note":"message"},"","private@example.org"],"support_note":"never show"}"""
        assertEquals(CoffeeMonth(month, 3000, listOf("Ada", "Emre")), fetch(data))
        assertEquals(emptyList<String>(), fetch("""{"month":"2026-12","usdCents":0,"supporters":[]}""")?.supporters)
        assertNull(fetch("""{"month":"2026-11","usdCents":100,"supporters":["Old"]}"""))
    }

    @Test
    fun `unavailable and invalid totals are distinct from a month with no coffees`() {
        val empty = """{"month":"2026-12","usdCents":0}"""
        assertEquals(CoffeeMonth(month, 0), fetch(empty))
        assertNull(fetch(null))
        assertNull(fetch("404: Not Found", 404))
        assertNull(fetch(empty, 503))
        assertNull(fetch("unavailable"))
        assertNull(fetch("""{"month":"2026-12"}"""))
        assertNull(fetch("""{"month":"2026-12","usdCents":-1}"""))
        assertNull(fetch("""{"month":"2026-12","usdCents":2.5}"""))
    }

    @Test
    fun `the goal is visible before the first response and distinguishes unavailable from zero`() {
        val context = ContextThemeWrapper(testContext, R.style.NormalTheme)
        val row = LayoutInflater.from(context).inflate(R.layout.dejavu_preference_coffee, null)
        val bar = row.findViewById<ProgressBar>(R.id.coffee_progress)
        val amount = row.findViewById<TextView>(R.id.coffee_amount)
        assertEquals(View.VISIBLE, bar.visibility)
        assertTrue(amount.text.endsWith("goal · $50"))
        assertEquals(5_000, bar.max)
        assertEquals(0, bar.progress)

        val goal = bar.parent as CoffeeGoalView
        goal.show(month, null)
        assertEquals("December goal · $50\nDonation total unavailable", amount.text.toString())
        assertEquals(View.VISIBLE, bar.visibility)

        goal.show(month, 0)
        assertEquals("December · $0 / $50", amount.text.toString())
        assertEquals(0, bar.progress)
    }

    @Test
    fun `the bar stops at fifty dollars and the amount keeps counting`() {
        val context = ContextThemeWrapper(testContext, R.style.NormalTheme)
        val row = LayoutInflater.from(context).inflate(R.layout.dejavu_preference_coffee, null)
        val bar = row.findViewById<ProgressBar>(R.id.coffee_progress)
        val amount = row.findViewById<TextView>(R.id.coffee_amount)
        val goal = bar.parent as CoffeeGoalView
        goal.show(month, 3_000)
        assertEquals("December · $30 / $50", amount.text.toString())
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals(5_000, bar.max)
        assertEquals(3_000, bar.progress)

        goal.show(month, 5_000)
        assertEquals("December · $50 / $50", amount.text.toString())
        assertEquals(5_000, bar.progress)

        goal.show(month, 5_550)
        assertEquals("December · $55.50 / $50", amount.text.toString())
        assertEquals(5_000, bar.progress)

        goal.show(month, 4_999)
        assertEquals("December · $49.99 / $50", amount.text.toString())
        assertEquals(4_999, bar.progress)
        goal.show(month, null)
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals("December goal · $50\nDonation total unavailable", amount.text.toString())
        assertEquals(0, bar.progress)
    }

    @Test
    fun `the bar turns colorful at twenty five dollars and keeps its colors up to the goal`() {
        val context = ContextThemeWrapper(testContext, R.style.NormalTheme)
        val row = LayoutInflater.from(context).inflate(R.layout.dejavu_preference_coffee, null)
        val bar = row.findViewById<ProgressBar>(R.id.coffee_progress)
        val goal = bar.parent as CoffeeGoalView
        goal.show(month, 2_499)
        assertNull(bar.foreground)

        goal.show(month, 2_500)
        val rainbow = bar.foreground
        assertNotNull(rainbow)
        for (cents in listOf(3_000, 4_999, 5_000, 5_550)) {
            goal.show(month, cents)
            assertSame(rainbow, bar.foreground)
        }

        goal.show(month, 2_499)
        assertNull(bar.foreground)
        goal.show(month, 4_000)
        goal.show(month, null)
        assertNull(bar.foreground)
    }

    @Test
    fun `the colors grow livelier with every five dollars from twenty five to the goal`() {
        val cents = listOf(0, 2_499, 2_500, 2_999, 3_000, 3_500, 4_000, 4_500, 4_999, 5_000, 12_000)
        assertEquals(listOf(0, 0, 1, 1, 2, 3, 4, 5, 5, 6, 6), cents.map(::coffeeLevel))
    }

    @Test
    fun `the supporter page bar fills and lights up like the Settings row`() {
        val bar = coffeeBar(ContextThemeWrapper(testContext, R.style.NormalTheme))
        assertEquals(5_000, bar.max)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, bar.importantForAccessibility)

        bar.showCoffee(2_000)
        assertEquals(2_000, bar.progress)
        assertNull(bar.foreground)

        bar.showCoffee(2_500)
        assertNotNull(bar.foreground)
        bar.showCoffee(9_000)
        assertEquals(5_000, bar.progress)
        assertNotNull(bar.foreground)
    }
}
