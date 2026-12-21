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
        assertEquals(2500, fetchCoffeeCents(client, month))
        assertNull(fetchCoffeeCents(client, month.plusMonths(1)))
    }

    @Test
    fun `unavailable and invalid totals are distinct from a month with no coffees`() {
        fun fetch(json: String?, status: Int = 200): Int? {
            val client =
                object : Client() {
                    override fun fetch(request: Request): Response {
                        if (json == null) throw IOException("offline")
                        return Response(request.url, status, MutableHeaders(), Response.Body(json.byteInputStream()))
                    }
                }
            return fetchCoffeeCents(client, month)
        }
        val empty = """{"month":"2026-12","usdCents":0}"""
        assertEquals(0, fetch(empty))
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
        assertTrue(amount.text.endsWith("goal · $100"))
        assertEquals(10_000, bar.max)
        assertEquals(0, bar.progress)

        val goal = bar.parent as CoffeeGoalView
        goal.show(month, null)
        assertEquals("December goal · $100\nDonation total unavailable", amount.text.toString())
        assertEquals(View.VISIBLE, bar.visibility)

        goal.show(month, 0)
        assertEquals("December · $0 / $100", amount.text.toString())
        assertEquals(0, bar.progress)
    }

    @Test
    fun `the bar stops at one hundred dollars and the amount keeps counting`() {
        val context = ContextThemeWrapper(testContext, R.style.NormalTheme)
        val row = LayoutInflater.from(context).inflate(R.layout.dejavu_preference_coffee, null)
        val bar = row.findViewById<ProgressBar>(R.id.coffee_progress)
        val amount = row.findViewById<TextView>(R.id.coffee_amount)
        val goal = bar.parent as CoffeeGoalView
        goal.show(month, 5_000)
        assertEquals("December · $50 / $100", amount.text.toString())
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals(10_000, bar.max)
        assertEquals(5_000, bar.progress)
        assertNull(bar.foreground)

        goal.show(month, 10_000)
        assertEquals("December · $100 / $100", amount.text.toString())
        assertEquals(10_000, bar.progress)
        val rainbow = bar.foreground
        assertNotNull(rainbow)

        goal.show(month, 10_525)
        assertEquals("December · $105.25 / $100", amount.text.toString())
        assertEquals(10_000, bar.progress)
        assertSame(rainbow, bar.foreground)

        goal.show(month, 9_999)
        assertEquals("December · $99.99 / $100", amount.text.toString())
        assertEquals(9_999, bar.progress)
        assertNull(bar.foreground)
        goal.show(month, 10_000)
        goal.show(month, null)
        assertNull(bar.foreground)
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals("December goal · $100\nDonation total unavailable", amount.text.toString())
        assertEquals(0, bar.progress)
    }
}
