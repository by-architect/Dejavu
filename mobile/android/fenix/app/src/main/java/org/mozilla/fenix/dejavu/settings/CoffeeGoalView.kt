/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Currency
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import org.json.JSONException
import org.json.JSONObject
import org.mozilla.fenix.Config
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.DejavuLinks
import org.mozilla.fenix.ext.components

private const val GOAL_CENTS = 5_000
private const val REFRESH_MS = 60_000L
private const val TIMEOUT_SECONDS = 5L

/** The current month's coffee donations, refreshed only while the row is on screen. */
internal class CoffeeGoalView(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var refresh: Job? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!Config.channel.isDebug) return
        val owner = findViewTreeLifecycleOwner() ?: return
        refresh =
            owner.lifecycleScope.launch {
                owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    val client = context.components.core.client
                    while (isActive) {
                        val month = YearMonth.now(ZoneOffset.UTC)
                        val cents = withContext(Dispatchers.IO) { fetchCoffeeCents(client, month) }
                        show(month, cents)
                        delay(REFRESH_MS)
                    }
                }
            }
    }

    override fun onDetachedFromWindow() {
        refresh?.cancel()
        super.onDetachedFromWindow()
    }

    internal fun show(month: YearMonth, cents: Int?) {
        val amount = findViewById<TextView>(R.id.coffee_amount)
        val bar = findViewById<ProgressBar>(R.id.coffee_progress)
        bar.isVisible = cents != null
        if (cents == null) {
            amount.setText(R.string.dejavu_settings_coffee_summary)
            return
        }
        val locale = resources.configuration.locales[0]
        val dollars =
            NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance("USD")
                minimumFractionDigits = 0
                maximumFractionDigits = 2
            }
        amount.text =
            resources.getString(
                R.string.dejavu_coffee_progress,
                month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale),
                dollars.format(BigDecimal.valueOf(cents.toLong(), 2)),
                dollars.format(BigDecimal.valueOf(GOAL_CENTS.toLong(), 2)),
            )
        bar.max = GOAL_CENTS
        bar.progress = cents.coerceAtMost(GOAL_CENTS)
    }
}

internal fun fetchCoffeeCents(client: Client, month: YearMonth): Int? {
    val request =
        Request(
            url = DejavuLinks.COFFEE_GOAL,
            connectTimeout = TIMEOUT_SECONDS to TimeUnit.SECONDS,
            readTimeout = TIMEOUT_SECONDS to TimeUnit.SECONDS,
            redirect = Request.Redirect.MANUAL,
            cookiePolicy = Request.CookiePolicy.OMIT,
            useCaches = false,
            private = true,
        )
    return try {
        client.fetch(request).use { response ->
            if (response.status != Response.SUCCESS) return null
            val goal = JSONObject(response.body.string())
            if (goal.optString("month") != month.toString()) return null
            (goal.opt("usdCents") as? Int)?.takeIf { it >= 0 }
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }
}
