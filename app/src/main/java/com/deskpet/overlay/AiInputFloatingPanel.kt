package com.deskpet.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** A compact single-input overlay; sending closes it and the pet replies in a bubble. */
internal class AiInputFloatingPanel(
    private val context: Context,
    private val wm: WindowManager,
    private val owner: LifecycleOwner,
    private val vmOwner: ViewModelStoreOwner,
    private val savedOwner: SavedStateRegistryOwner,
    private val onSend: (String) -> Unit,
    private val onInteraction: () -> Unit,
    private val onClose: () -> Unit
) {
    private var view: ComposeView? = null
    private fun px(value: Float) = (value * context.resources.displayMetrics.density).toInt()

    fun show(petId: String, petX: Float, petY: Float, width: Int, height: Int, safe: Rect) {
        dismiss()
        val input = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(vmOwner)
            setViewTreeSavedStateRegistryOwner(savedOwner)
            setContent {
                com.deskpet.ui.PetTheme(petId) {
                    var message by remember { mutableStateOf("") }
                    val focus = remember { FocusRequester() }
                    val keyboard = LocalSoftwareKeyboardController.current
                    LaunchedEffect(Unit) {
                        delay(150)
                        focus.requestFocus()
                        keyboard?.show()
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 8.dp,
                        modifier = Modifier.fillMaxWidth().border(
                            1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("💬 和小伙伴说话", style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { dismiss(); onInteraction() }) {
                                    Text("互动")
                                }
                                TextButton(onClick = { dismiss(); onClose() }) { Text("✕") }
                            }
                            OutlinedTextField(
                                value = message,
                                onValueChange = { message = it.take(1200) },
                                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                                placeholder = { Text("输入后，小伙伴会冒气泡回复～") },
                                minLines = 1, maxLines = 3
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Button(
                                    onClick = {
                                        val text = message.trim()
                                        if (text.isNotBlank()) {
                                            dismiss()
                                            onSend(text)
                                        }
                                    },
                                    enabled = message.isNotBlank()
                                ) { Text("发送") }
                            }
                        }
                    }
                }
            }
        }
        val windowWidth = px(280f).coerceAtMost(safe.width() - px(16f))
        val expectedHeight = px(190f).coerceAtMost(safe.height() - px(24f))
        val x = (petX + width / 2f - windowWidth / 2f).toInt()
            .coerceIn(safe.left + px(8f), (safe.right - windowWidth - px(8f)).coerceAtLeast(safe.left + px(8f)))
        val y = (petY + height + px(8f)).toInt()
            .let { if (it + expectedHeight > safe.bottom) (petY - expectedHeight - px(8f)).toInt() else it }
            .coerceIn(safe.top + px(8f), (safe.bottom - expectedHeight - px(8f)).coerceAtLeast(safe.top + px(8f)))
        val p = WindowManager.LayoutParams(
            windowWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.LEFT or Gravity.TOP
            this.x = x
            this.y = y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        try {
            wm.addView(input, p)
            view = input
        } catch (e: Exception) {
            input.disposeComposition()
            onClose()
        }
    }

    fun dismiss() {
        view?.let {
            runCatching { wm.removeView(it) }
            it.disposeComposition()
        }
        view = null
    }
}
