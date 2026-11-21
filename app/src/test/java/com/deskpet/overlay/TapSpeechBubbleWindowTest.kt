package com.deskpet.overlay

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression for the user's screen recording: one frame showed the entire
 * previous tiny speech bubble magnified to screen size. No text change,
 * hide/show, thinking switch or follow() may resize the WM buffer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class TapSpeechBubbleWindowTest {
    private class FakeWindows {
        val added = mutableListOf<View>()
        val updatedDimensions = mutableListOf<Pair<Int, Int>>()
        val removed = mutableListOf<View>()
        val manager = Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java)
        ) { _, method, args ->
            when (method.name) {
                "addView" -> {
                    val v = args!![0] as View
                    v.layoutParams = args[1] as ViewGroup.LayoutParams
                    added.add(v)
                }
                "updateViewLayout" -> {
                    val v = args!![0] as View
                    val p = args[1] as WindowManager.LayoutParams
                    v.layoutParams = p
                    updatedDimensions.add(p.width to p.height)
                }
                "removeView", "removeViewImmediate" -> removed.add(args!![0] as View)
            }
            null
        } as WindowManager
    }

    @Test fun sentenceLengthAndThinkingDoNotResizeOrRecreateTheSystemWindow() {
        val windows = FakeWindows()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bubble = TapSpeechBubble(context, windows.manager)
        val bounds = Rect(0, 0, 1080, 1920)

        bubble.warm()
        assertEquals("speech + thinking attached before the first tap", 2, windows.added.size)
        val surface = windows.added[0] as FrameLayout
        val speech = surface.getChildAt(0) as TextView
        val params = surface.layoutParams as WindowManager.LayoutParams
        val originalSize = params.width to params.height
        assertTrue(params.width > 0 && params.height > 0)
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, speech.layoutParams.width)
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, speech.layoutParams.height)
        assertEquals(View.INVISIBLE, speech.visibility)

        bubble.show("你来啦！")
        bubble.follow(330f, 850f, 210, 220, bounds)
        assertEquals(View.VISIBLE, speech.visibility)
        assertEquals(originalSize, params.width to params.height)

        bubble.show("帽子戴好了，今天也陪你开工。")
        bubble.follow(340f, 830f, 210, 220, bounds)
        bubble.show("这是一段更长的预设台词，用来保证换成长句之后也不会让 Android 把旧气泡的图像放大到整个屏幕。".repeat(2))
        bubble.follow(350f, 820f, 210, 220, bounds)
        assertEquals(originalSize, params.width to params.height)
        assertTrue(windows.updatedDimensions.isNotEmpty())
        assertTrue(windows.updatedDimensions.all { it == originalSize })

        bubble.setThinking(true)
        bubble.follow(350f, 820f, 210, 220, bounds)
        bubble.show("继续戳戳")
        bubble.dismissSpeech()
        bubble.show("下一句立即显示")
        bubble.follow(370f, 810f, 210, 220, bounds)
        assertEquals("no new system windows while talking", 2, windows.added.size)
        assertTrue(windows.updatedDimensions.all { (w, h) ->
            (w to h) == originalSize ||
                (w to h) == ((windows.added[1].layoutParams as WindowManager.LayoutParams).width to
                    (windows.added[1].layoutParams as WindowManager.LayoutParams).height)
        })
        assertEquals(View.VISIBLE, speech.visibility)

        bubble.dismiss()
        assertEquals(2, windows.removed.size)
    }

    @Test fun emptyTextDoesNotDestroyThinkingAndVisibleTextRemainsWrapContent() {
        val windows = FakeWindows()
        val bubble = TapSpeechBubble(ApplicationProvider.getApplicationContext(), windows.manager)
        bubble.warm()
        bubble.setThinking(true)
        val chip = windows.added[1]
        bubble.show("")
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals(View.INVISIBLE, (windows.added[0] as FrameLayout).getChildAt(0).visibility)
        bubble.show("短句")
        assertEquals(2, windows.added.size)
        assertEquals(View.VISIBLE, (windows.added[0] as FrameLayout).getChildAt(0).visibility)
        bubble.dismiss()
    }
}
