package com.deskpet.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.min

/**
 * Speech is drawn inside a transparent FIXED-SIZE surface. On some Android/Harmony
 * compositors, changing a translucent TYPE_APPLICATION_OVERLAY's width/height
 * while it contains an old tiny frame causes that old buffer to be magnified
 * across the screen for one frame. Never resize the WM surface for new text.
 *
 * The visible rounded TextView remains WRAP_CONTENT inside that fixed surface.
 * All windows are FLAG_NOT_TOUCHABLE and are unrelated to PNG or AI APIs.
 */
internal class TapSpeechBubble(
    private val context: Context,
    private val wm: WindowManager,
    private val currentPet: () -> String? = { null }
) {
    private var speechSurface: FrameLayout? = null
    private var speechText: TextView? = null
    private var thinkingView: TextView? = null

    private val density get() = context.resources.displayMetrics.density
    private fun px(dp: Float): Int = (dp * density).toInt().coerceAtLeast(1)
    private val surfaceWidth get() = min(
        px(245f), (context.resources.displayMetrics.widthPixels - px(16f)).coerceAtLeast(1)
    )
    private val surfaceHeight get() = min(
        px(176f), (context.resources.displayMetrics.heightPixels / 3).coerceAtLeast(1)
    )

    private fun windowParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        // Android 12+ restricts touches through highly opaque untrusted overlays.
        alpha = 0.75f
        gravity = Gravity.TOP or Gravity.LEFT
    }

    private val prefs by lazy { context.getSharedPreferences("nest_appearance", 0) }

    private fun tint(view: TextView, thinking: Boolean = false) {
        val style = com.deskpet.ui.readNestStyle(prefs, currentPet())
        val night = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val ink = when (style) {
            com.deskpet.ui.NestStyle.Moon -> 0xff263d30
            com.deskpet.ui.NestStyle.Sea -> 0xff193f53
            com.deskpet.ui.NestStyle.Star -> 0xff503918
        }.toInt()
        val paper = when (style) {
            com.deskpet.ui.NestStyle.Moon -> 0xfff4fff7
            com.deskpet.ui.NestStyle.Sea -> 0xfff1faff
            com.deskpet.ui.NestStyle.Star -> 0xfffff8e7
        }.toInt()
        val edge = android.graphics.Color.rgb((style.swatch.red * 255).toInt(),
            (style.swatch.green * 255).toInt(), (style.swatch.blue * 255).toInt())
        view.setTextColor(if (night) paper else ink)
        (view.background as? GradientDrawable)?.apply {
            setColor(if (night) ink else if (thinking) edge else paper)
            setStroke(px(1f), edge)
        }
    }

    fun show(message: String, reveal: Boolean = true) {
        val safe = message.trim().take(180)
        if (safe.isEmpty()) {
            dismissSpeech()
            return
        }

        var text = speechText
        if (speechSurface == null) {
            // Never make the speech TextView itself an Android window. Its width
            // changes with the sentence, so the WM surface must not follow it.
            val surface = FrameLayout(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
            }
            text = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(Color.rgb(53, 75, 64))
                setLineSpacing(px(2f).toFloat(), 1f)
                setPadding(px(12f), px(9f), px(12f), px(9f))
                maxLines = 6
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                maxWidth = surfaceWidth
                maxHeight = surfaceHeight
                background = GradientDrawable().apply {
                    setColor(Color.rgb(250, 255, 251))
                    setCornerRadius(px(16f).toFloat())
                    setStroke(px(1f), Color.rgb(179, 216, 196))
                }
                elevation = px(3f).toFloat()
                visibility = View.INVISIBLE
            }
            surface.addView(
                text,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                )
            )
            try {
                wm.addView(surface, windowParams(surfaceWidth, surfaceHeight))
                speechSurface = surface
                speechText = text
            } catch (_: Exception) {
                return
            }
        }
        // The parent remains transparent and permanently the same size.
        // Only this child's text/visibility changes between taps.
        text?.let { tint(it) }
        text?.text = safe
        text?.visibility = if (reveal) View.VISIBLE else View.INVISIBLE
    }

    /** Attach both invisible windows BEFORE the first interaction. */
    fun warm() {
        show("…", reveal = false)
        setThinking(true, prewarm = true)
    }

    fun setThinking(active: Boolean, prewarm: Boolean = false) {
        if (!active) {
            thinkingView?.visibility = View.INVISIBLE
            return
        }
        thinkingView?.let {
            tint(it, true)
            it.visibility = if (prewarm) View.INVISIBLE else View.VISIBLE
            return
        }
        val chip = TextView(context).apply {
            text = "…"
            contentDescription = "AI 正在回复"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.rgb(53, 92, 68))
            setPadding(px(6f), px(1f), px(6f), px(4f))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(226, 245, 230))
                setCornerRadius(px(20f).toFloat())
                setStroke(px(1f), Color.rgb(166, 212, 180))
            }
            visibility = View.INVISIBLE
        }
        tint(chip, true)
        // The thinking chip also keeps a fixed-size WM buffer and only moves.
        try {
            wm.addView(chip, windowParams(px(40f), px(36f)))
            thinkingView = chip
            chip.visibility = if (prewarm) View.INVISIBLE else View.VISIBLE
        } catch (_: Exception) {
            thinkingView = null
        }
    }

    fun follow(petX: Float, petY: Float, petWidth: Int, petHeight: Int, safe: Rect) {
        val margin = px(8f)
        val speech = speechSurface
        val text = speechText
        if (speech != null && text?.visibility == View.VISIBLE) {
            (speech.layoutParams as? WindowManager.LayoutParams)?.let { p ->
                // Both window dimensions stay CONSTANT. Do not use a measured
                // text width/height as WM width/height or Android may stretch
                // the previous tiny buffer to full screen for a video frame.
                val w = p.width.coerceAtLeast(1)
                val h = p.height.coerceAtLeast(1)
                val x = (petX + petWidth / 2f - w / 2f).toInt()
                    .coerceIn(safe.left + margin, (safe.right - w - margin).coerceAtLeast(safe.left + margin))
                val above = (petY - h - px(10f)).toInt()
                val putAbove = above >= safe.top + margin
                val desiredY = if (putAbove) above else (petY + petHeight + px(10f)).toInt()
                val y = desiredY.coerceIn(safe.top + margin,
                    (safe.bottom - h - margin).coerceAtLeast(safe.top + margin))

                val alignment = (if (putAbove) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
                (text.layoutParams as? FrameLayout.LayoutParams)?.let { child ->
                    if (child.gravity != alignment) {
                        child.gravity = alignment
                        text.layoutParams = child // Only re-layout child; parent WM size stays fixed.
                    }
                }
                if (p.x != x || p.y != y) {
                    p.x = x
                    p.y = y
                    try { wm.updateViewLayout(speech, p) } catch (_: Exception) { dismissSpeech() }
                }
            }
        }
        thinkingView?.takeIf { it.visibility == View.VISIBLE }?.let { chip ->
            (chip.layoutParams as? WindowManager.LayoutParams)?.let { p ->
                val w = p.width.coerceAtLeast(1)
                val h = p.height.coerceAtLeast(1)
                val x = (petX + petWidth - w / 2f).toInt()
                    .coerceIn(safe.left + margin, (safe.right - w - margin).coerceAtLeast(safe.left + margin))
                val y = (petY - h / 2f).toInt()
                    .coerceIn(safe.top + margin, (safe.bottom - h - margin).coerceAtLeast(safe.top + margin))
                if (p.x != x || p.y != y) {
                    p.x = x
                    p.y = y
                    try { wm.updateViewLayout(chip, p) } catch (_: Exception) { setThinking(false) }
                }
            }
        }
    }

    /** Hides ONLY speech; waiting AI status stays visible. */
    fun dismissSpeech() {
        speechText?.visibility = View.INVISIBLE
    }

    /** Full cleanup on pet switch / service destruction. */
    fun dismiss() {
        speechSurface?.let { runCatching { wm.removeView(it) } }
        speechSurface = null
        speechText = null
        thinkingView?.let { runCatching { wm.removeView(it) } }
        thinkingView = null
    }
}
