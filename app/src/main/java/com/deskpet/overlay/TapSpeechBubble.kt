package com.deskpet.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/**
 * Display-only overlay: NEVER receives taps, cannot steal focus or drag/scale gestures.
 * Kept separate from the pet canvas so the character's hitbox and saved size never change.
 * No images, TTS, APIs or network resources involved.
 */
internal class TapSpeechBubble(
    private val context: Context,
    private val wm: WindowManager
) {
    private var view: TextView? = null
    // Thinking is an independent non-touchable chip: fixed tap speech can update
    // immediately without hiding the ongoing model request status.
    private var thinkingView: TextView? = null
    private val density get() = context.resources.displayMetrics.density
    private fun px(dp: Float) = (dp * density).toInt()

    fun show(message: String, reveal: Boolean = true) {
        val safe = message.trim().take(180)
        if (safe.isEmpty()) { dismiss(); return }
        val bubble = view ?: TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.rgb(53, 75, 64))
            setLineSpacing(px(2f).toFloat(), 1f)
            setPadding(px(12f), px(9f), px(12f), px(9f))
            maxLines = 6
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(250, 255, 251))
                setCornerRadius(px(16f).toFloat())
                setStroke(px(1f).coerceAtLeast(1), Color.rgb(179, 216, 196))
            }
            elevation = px(3f).toFloat()
        }
        bubble.text = safe
        bubble.visibility = if (reveal) View.VISIBLE else View.INVISIBLE
        // Android 12+ blocks touch-through of untrusted overlays above the opacity threshold.
        // Use a sub-0.8 window alpha so underlying apps remain usable when a bubble is visible.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            alpha = 0.75f
            gravity = Gravity.TOP or Gravity.LEFT
        }
        try {
            if (view == null) {
                wm.addView(bubble, params)
                view = bubble
            }
            bubble.visibility = if (reveal) View.VISIBLE else View.INVISIBLE
        } catch (_: Exception) {
            view = null
        }
    }

    /** Attach the transparent speech surface once at startup, not during first tap. */
    fun warm() {
        if (view != null) return
        show("…", reveal = false)
        setThinking(true, prewarm = true)
    }

    fun setThinking(active: Boolean, prewarm: Boolean = false) {
        if (!active) {
            thinkingView?.visibility = View.INVISIBLE
            return
        }
        if (thinkingView != null) {
            thinkingView?.visibility = if (prewarm) View.INVISIBLE else View.VISIBLE
            return
        }
        val chip = TextView(context).apply {
            text = "…"
            contentDescription = "AI 正在回复"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.rgb(53, 92, 68))
            setPadding(px(9f), px(1f), px(9f), px(5f))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(226, 245, 230))
                setCornerRadius(px(20f).toFloat())
                setStroke(px(1f).coerceAtLeast(1), Color.rgb(166, 212, 180))
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            alpha = 0.75f
            gravity = Gravity.TOP or Gravity.LEFT
        }
        try {
            chip.visibility = View.INVISIBLE
            wm.addView(chip, params)
            thinkingView = chip
            chip.visibility = if (prewarm) View.INVISIBLE else View.VISIBLE
        } catch (_: Exception) {
            thinkingView = null
        }
    }

    fun follow(petX: Float, petY: Float, petWidth: Int, petHeight: Int, safe: Rect) {
        val margin = px(8f)
        view?.takeIf { it.visibility == View.VISIBLE }?.let { v ->
            val maxBubbleWidth = min(px(245f), max(px(130f), safe.width() - px(16f)))
            v.maxWidth = maxBubbleWidth
            v.measure(
                View.MeasureSpec.makeMeasureSpec(maxBubbleWidth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val width = v.measuredWidth.coerceAtLeast(1)
            val height = v.measuredHeight.coerceAtLeast(1)
            val xMax = (safe.right - margin - width).coerceAtLeast(safe.left + margin)
            val x = (petX + petWidth / 2f - width / 2f).toInt()
                .coerceIn(safe.left + margin, xMax)
            val above = petY.toInt() - height - px(10f)
            val below = (petY + petHeight + px(10f)).toInt()
            val intendedY = if (above >= safe.top) above else below
            val y = intendedY.coerceIn(safe.top, (safe.bottom - height).coerceAtLeast(safe.top))
            (v.layoutParams as? WindowManager.LayoutParams)?.let { p ->
                p.x = x
                p.y = y
                p.width = width
                p.height = height
                try { wm.updateViewLayout(v, p) } catch (_: Exception) { dismissSpeech() }
            }
        }
        thinkingView?.takeIf { it.visibility == View.VISIBLE }?.let { v ->
            v.measure(
                View.MeasureSpec.makeMeasureSpec(px(80f), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val width = v.measuredWidth.coerceAtLeast(1)
            val height = v.measuredHeight.coerceAtLeast(1)
            val x = (petX + petWidth - width / 2f).toInt()
                .coerceIn(safe.left + margin, (safe.right - width - margin).coerceAtLeast(safe.left + margin))
            val y = (petY - height / 2f).toInt()
                .coerceIn(safe.top, (safe.bottom - height).coerceAtLeast(safe.top))
            (v.layoutParams as? WindowManager.LayoutParams)?.let { p ->
                p.x = x
                p.y = y
                p.width = width
                p.height = height
                try { wm.updateViewLayout(v, p) } catch (_: Exception) { setThinking(false) }
            }
        }
    }

    /** Hides a completed speech bubble without erasing the pending AI indicator. */
    fun dismissSpeech() {
        // Keep the attached, non-touchable window to prevent add/remove flicker
        // when rapidly tapping again. Full cleanup is done on pet/service exit.
        view?.visibility = View.INVISIBLE
    }

    fun dismiss() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        thinkingView?.let { runCatching { wm.removeView(it) } }
        thinkingView = null
    }
}
