/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.settings

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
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
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Currency
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.Response
import org.json.JSONException
import org.json.JSONObject
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.DejavuLinks
import org.mozilla.fenix.dejavu.ui.DejavuMotion
import org.mozilla.fenix.ext.components

internal const val GOAL_CENTS = 5_000
internal const val RAINBOW_CENTS = 2_500
private const val LEVEL_CENTS = 500
private const val GOAL_LEVEL = (GOAL_CENTS - RAINBOW_CENTS) / LEVEL_CENTS + 1
private const val SHINE_LEVEL = 2
private const val SWEEP_LEVEL = 3
private const val GLOW_LEVEL = 4
private const val SPARKLE_LEVEL = 5
private const val FILL_MS = 850L
private const val FLOW_MS = 8_000f
private const val SWEEP_MS = 5_000f
private const val GLOW_MS = 2_500f
private const val SPARKLE_MS = 3_400f
private const val FASTER = 0.8f
private const val SHINE_ALPHA = 0.35f
private const val SWEEP_ALPHA = 0.7f
private const val SWEEP_WIDTH = 0.25f
private const val GLOW_ALPHA = 0.9f
private const val GLOW_SIZE = 2f
private const val SPARKLES = 4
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
            fill =
                ValueAnimator.ofInt(bar.progress, target).apply {
                    duration = FILL_MS
                    addUpdateListener { bar.showCoffee(it.animatedValue as Int) }
                    start()
                }
        } else {
            bar.showCoffee(target)
        }
    }
}

/**
 * How colorful the coffee bar is at [cents]: not at all below [RAINBOW_CENTS], then one more level for each
 * [LEVEL_CENTS], up to [GOAL_LEVEL] at the goal.
 */
internal fun coffeeLevel(cents: Int): Int =
    if (cents < RAINBOW_CENTS) 0 else (cents.coerceAtMost(GOAL_CENTS) - RAINBOW_CENTS) / LEVEL_CENTS + 1

/** Fills this coffee bar to [cents] of [GOAL_CENTS], in color from [RAINBOW_CENTS] on. */
internal fun ProgressBar.showCoffee(cents: Int) {
    progress = cents.coerceIn(0, GOAL_CENTS)
    foreground = if (progress < RAINBOW_CENTS) null else foreground as? CoffeeRainbow ?: CoffeeRainbow(this)
}

/** A coffee bar like the Settings row's, for a screen that lays it out itself. */
@SuppressLint("InflateParams")
internal fun coffeeBar(context: Context): ProgressBar =
    (LayoutInflater.from(context).inflate(R.layout.dejavu_coffee_progress, null) as ProgressBar).apply {
        max = GOAL_CENTS
    }

/**
 * The filled part of a coffee bar in colors that flow toward its end, livelier at each [coffeeLevel]: every level moves
 * faster and adds a color until all seven are there, the 2nd gives it a shine, the 3rd a light that sweeps along it,
 * the 4th a glow that pulses at its end and the 5th sparkles; the goal doubles the light and the sparkles. It stands
 * still when animations are off.
 */
private class CoffeeRainbow(private val bar: ProgressBar) : Drawable() {
    private val palette =
        listOf(
                R.color.dejavu_accent_orange,
                R.color.dejavu_accent_pink,
                R.color.dejavu_accent_purple,
                R.color.dejavu_accent_blue,
                R.color.dejavu_accent_cyan,
                R.color.dejavu_accent_green,
                R.color.dejavu_accent_yellow,
            )
            .map(bar.context::getColor)
    private val colors = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweep = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val star =
        Path().apply {
            moveTo(0f, -1f)
            quadTo(0f, 0f, 1f, 0f)
            quadTo(0f, 0f, 0f, 1f)
            quadTo(0f, 0f, -1f, 0f)
            quadTo(0f, 0f, 0f, -1f)
            close()
        }
    private val filled = RectF()
    private val shift = Matrix()
    private var sweepWidth = 0f
    private var colored = 0

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        colored = 0
        if (bounds.isEmpty) return
        val height = bounds.height().toFloat()
        val clear = white(0f)
        sweepWidth = bounds.width() * SWEEP_WIDTH
        shine.shader = LinearGradient(0f, 0f, 0f, height / 2, white(SHINE_ALPHA), clear, Shader.TileMode.CLAMP)
        val light = intArrayOf(clear, white(SWEEP_ALPHA), clear)
        sweep.shader = LinearGradient(0f, 0f, sweepWidth, 0f, light, null, Shader.TileMode.CLAMP)
        glow.shader = RadialGradient(0f, 0f, height * GLOW_SIZE, white(GLOW_ALPHA), clear, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val level = coffeeLevel(bar.progress)
        if (level == 0 || bounds.isEmpty) return
        val width = bounds.width().toFloat()
        val radius = bounds.height() / 2f
        if (colored != level) {
            colored = level
            colors.shader = rainbow(level, width)
        }
        val pace = DejavuMotion.scaleFactor * FASTER.pow(level - 1)
        val time = if (pace > 0f) SystemClock.uptimeMillis() / pace.toDouble() else null
        filled.set(0f, 0f, width * bar.progress / bar.max, radius * 2)
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) canvas.scale(-1f, 1f, width / 2, 0f)
        shift.setTranslate(width * cycle(time, FLOW_MS), 0f)
        colors.shader.setLocalMatrix(shift)
        canvas.drawRoundRect(filled, radius, radius, colors)
        drawEffects(canvas, level, time, radius)
        canvas.restoreToCount(saved)
        if (time != null) bar.postInvalidateOnAnimation()
    }

    /** What [level] adds over the colors; the sweeping light and the sparkles only while [time] moves on. */
    private fun drawEffects(canvas: Canvas, level: Int, time: Double?, radius: Float) {
        if (level >= SHINE_LEVEL) canvas.drawRoundRect(filled, radius, radius, shine)
        if (level >= GLOW_LEVEL) drawGlow(canvas, time, radius)
        if (time == null) return
        val lights = if (level == GOAL_LEVEL) 2 else 1
        if (level >= SWEEP_LEVEL) drawSweeps(canvas, time, lights, radius)
        if (level >= SPARKLE_LEVEL) drawSparkles(canvas, time, SPARKLES * lights, radius)
    }

    /** The colors of [level] across [width]: back the way they came, until all of them are there and go round. */
    private fun rainbow(level: Int, width: Float): Shader {
        val hues = palette.take(level + 2)
        val loop = if (hues.size < palette.size) hues + hues.asReversed().drop(1) else hues + hues.first()
        return LinearGradient(0f, 0f, width, 0f, loop.toIntArray(), null, Shader.TileMode.REPEAT)
    }

    private fun drawSweeps(canvas: Canvas, time: Double, count: Int, radius: Float) {
        repeat(count) { index ->
            // Each light crosses in the first 60% of its time and rests in the rest.
            val travel = cycle(time, SWEEP_MS, index.toDouble() / count) / 0.6f
            if (travel < 1f) {
                val eased = travel * travel * (3 - 2 * travel)
                shift.setTranslate((filled.right + sweepWidth) * eased - sweepWidth, 0f)
                sweep.shader.setLocalMatrix(shift)
                canvas.drawRoundRect(filled, radius, radius, sweep)
            }
        }
    }

    private fun drawGlow(canvas: Canvas, time: Double?, radius: Float) {
        // From 40% to full strength and back.
        val strength = 0.7f - 0.3f * cos(2 * PI.toFloat() * cycle(time, GLOW_MS))
        glow.color = white(strength)
        shift.setTranslate(filled.right - radius, radius)
        glow.shader.setLocalMatrix(shift)
        canvas.drawRoundRect(filled, radius, radius, glow)
    }

    private fun drawSparkles(canvas: Canvas, time: Double, count: Int, radius: Float) {
        repeat(count) { index ->
            val age = time / SPARKLE_MS + index.toDouble() / count
            val life = (age - floor(age)).toFloat()
            val shown = sin(PI.toFloat() * life)
            // A new place each time it twinkles, spread evenly over the bar by the golden ratio.
            val place = (floor(age) * 0.618034 + index.toDouble() / count).let { it - floor(it) }.toFloat()
            val x = filled.right * (0.06f + 0.88f * place)
            val size = radius * 1.2f * shown
            val turn = 90f * life
            sparkle.color = white(shown)
            val saved = canvas.save()
            canvas.translate(x, radius)
            canvas.rotate(turn)
            canvas.scale(size, size)
            canvas.drawPath(star, sparkle)
            canvas.restoreToCount(saved)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Suppress("OVERRIDE_DEPRECATION") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** How far, from 0 to 1, a motion that repeats every [period] is at [time]; at its start when nothing moves. */
private fun cycle(time: Double?, period: Float, offset: Double = 0.0): Float =
    if (time == null) 0f else (time / period + offset).let { it - floor(it) }.toFloat()

private fun white(alpha: Float) = Color.argb(alpha, 1f, 1f, 1f)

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

internal data class CoffeeMonth(val month: YearMonth, val usdCents: Int? = null, val supporters: List<String>? = null)

internal fun coffeeMonths(client: Client) = flow {
    while (true) {
        val month = YearMonth.now(ZoneOffset.UTC)
        emit(fetchCoffeeMonth(client, month) ?: CoffeeMonth(month))
        delay(REFRESH_MS)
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
            val goal = JSONObject(response.body.string())
            if (goal.optString("month") != month.toString()) return null
            val cents = (goal.opt("usdCents") as? Int)?.takeIf { it >= 0 } ?: return null
            val supporters =
                goal.optJSONArray("supporters")?.let { names ->
                    (0 until names.length())
                        .mapNotNull { index ->
                            (names.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() && '@' !in it }
                        }
                        .distinctBy { it.lowercase() }
                }
            CoffeeMonth(month, cents, supporters)
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }
}
