/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.PaintDrawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.util.Currency
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.DejavuLinks
import org.mozilla.fenix.dejavu.ui.DejavuMotion
import org.mozilla.fenix.ext.components

internal const val GOAL_CENTS = 5_000
private const val FILL_MS = 850L
private const val SWEEP_MS = 4_000L
private val REFRESH_MS = TimeUnit.MINUTES.toMillis(15)
private const val TIMEOUT_SECONDS = 5L

/** The current month's coffee donations, refreshed only while the row is on screen. */
internal class CoffeeGoalView(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var refresh: Job? = null
    private var fill: ValueAnimator? = null
    private val bar by lazy { findViewById<ProgressBar>(R.id.coffee_progress) }

    override fun onFinishInflate() {
        super.onFinishInflate()
        bar.max = GOAL_CENTS
        show(YearMonth.now(ZoneOffset.UTC), null, loading = true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val owner = findViewTreeLifecycleOwner() ?: return
        refresh =
            owner.lifecycleScope.launch {
                owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    coffeeMonths(context.components.core.client).collect { show(it.month, it.usdCents) }
                }
            }
    }

    override fun onDetachedFromWindow() {
        refresh?.cancel()
        fill?.cancel()
        super.onDetachedFromWindow()
    }

    internal fun show(month: YearMonth, cents: Int?, loading: Boolean = false) {
        val amount = findViewById<TextView>(R.id.coffee_amount)
        amount.text = context.coffeeProgress(month, cents, loading)
        val target = (cents ?: 0).coerceIn(0, GOAL_CENTS)
        fill?.cancel()
        if (target > bar.progress && bar.isShown && DejavuMotion.animates) {
            fill = ValueAnimator.ofInt(bar.progress, target).apply {
                duration = FILL_MS
                addUpdateListener { setProgress(it.animatedValue as Int) }
                start()
            }
        } else {
            setProgress(target)
        }
    }

    private fun setProgress(value: Int) {
        bar.progress = value
        if (value == GOAL_CENTS) {
            if (bar.foreground == null) bar.foreground = CoffeeRainbow(bar)
        } else {
            bar.foreground = null
        }
    }
}

private class CoffeeRainbow(private val bar: ProgressBar) : PaintDrawable() {
    private val matrix = Matrix()
    private val colors = listOf(
        R.color.dejavu_accent_yellow,
        R.color.dejavu_accent_orange,
        R.color.dejavu_accent_pink,
        R.color.dejavu_accent_purple,
        R.color.dejavu_accent_blue,
        R.color.dejavu_accent_cyan,
        R.color.dejavu_accent_green,
        R.color.dejavu_accent_yellow,
    ).map(bar.context::getColor).toIntArray()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        if (bounds.isEmpty) return
        setCornerRadius(bounds.height() / 2f)
        paint.shader = LinearGradient(0f, 0f, bounds.width().toFloat(), 0f, colors, null, Shader.TileMode.REPEAT)
    }

    override fun draw(canvas: Canvas) {
        val duration = (SWEEP_MS * DejavuMotion.scaleFactor).toLong()
        if (duration > 0) {
            val offset = (SystemClock.uptimeMillis() % duration) * bounds.width().toFloat() / duration
            matrix.setTranslate(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -offset else offset, 0f)
            paint.shader?.setLocalMatrix(matrix)
            bar.postInvalidateOnAnimation()
        }
        super.draw(canvas)
    }
}

internal fun Context.coffeeProgress(month: YearMonth, cents: Int?, loading: Boolean = false): String {
    val locale = resources.configuration.locales[0]
    val dollars =
        NumberFormat.getCurrencyInstance(locale).apply {
            currency = Currency.getInstance("USD")
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }
    val monthName = month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    val goal = dollars.format(BigDecimal.valueOf(GOAL_CENTS.toLong(), 2))
    if (cents == null) {
        val target = getString(R.string.dejavu_coffee_goal, monthName, goal)
        return if (loading) target else "$target\n${getString(R.string.dejavu_coffee_total_unavailable)}"
    }
    if (cents % 100 != 0) dollars.minimumFractionDigits = 2
    val raised = dollars.format(BigDecimal.valueOf(cents.toLong(), 2))
    return getString(R.string.dejavu_coffee_progress, monthName, raised, goal)
}

internal data class CoffeeMonth(
    val month: YearMonth,
    val usdCents: Int? = null,
    val supporters: List<String>? = null,
    val history: Map<YearMonth, List<String>> = emptyMap(),
)

internal fun coffeeMonths(client: Client) = flow {
    while (true) {
        val month = YearMonth.now(ZoneOffset.UTC)
        emit(fetchCoffeeMonth(client, month) ?: CoffeeMonth(month))
        val nextMonth = month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        delay(minOf(REFRESH_MS, nextMonth.toEpochMilli() - Instant.now().toEpochMilli()))
    }
}
    .flowOn(Dispatchers.IO)

internal fun fetchCoffeeMonth(client: Client, month: YearMonth): CoffeeMonth? {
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
            JSONObject(response.body.string()).coffeeMonth(month)
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }
}

private fun JSONObject.coffeeMonth(month: YearMonth): CoffeeMonth? {
    val published = parseMonth(optString("month"))?.takeIf { it <= month } ?: return null
    val cents = (opt("usdCents") as? Int)?.takeIf { it >= 0 } ?: return null
    val supporters = optJSONArray("supporters")?.publicNames()
    val history = sortedMapOf<YearMonth, List<String>>(reverseOrder())
    optJSONObject("history")?.let { past ->
        for (key in past.keys()) {
            val date = parseMonth(key) ?: continue
            val names = past.optJSONArray(key)?.publicNames().orEmpty()
            if (date < published && names.isNotEmpty()) history[date] = names
        }
    }
    return if (published == month) {
        CoffeeMonth(month, cents, supporters, history)
    } else {
        // GitHub can still serve last month's snapshot just after midnight UTC.
        if (!supporters.isNullOrEmpty()) history[published] = supporters
        history.takeIf { it.isNotEmpty() }?.let { CoffeeMonth(month, history = it) }
    }
}

private fun parseMonth(value: String): YearMonth? =
    try {
        YearMonth.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }

private fun JSONArray.publicNames(): List<String> =
    (0 until length())
        .mapNotNull { index ->
            (opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() && '@' !in it && "://" !in it }
        }
        .distinctBy { it.lowercase() }
