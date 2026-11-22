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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * The hold-and-release menu is always available, even for single-frame PNG pets.
 * Previously onHoldMenu returned early for non-layered / one-form pets, so
 * feeding, bathing and playing became unreachable without double-tapping.
 *
 * Use the same interaction and wardrobe panels; no new profile or items store.
 */
internal class PetQuickMenuPanel(
    private val context: Context,
    private val wm: WindowManager,
    private val lifecycleOwner: LifecycleOwner,
    private val vmOwner: ViewModelStoreOwner,
    private val stateOwner: SavedStateRegistryOwner
) {
    private var view: ComposeView? = null
    private fun px(dp: Int) = (dp * context.resources.displayMetrics.density).toInt()

    fun show(
        x: Float, y: Float, petW: Int, petH: Int, safe: Rect,
        hasWardrobe: Boolean, onWardrobe: () -> Unit,
        onInteraction: () -> Unit, onClose: () -> Unit
    ) {
        dismiss()
        val root = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(vmOwner)
            setViewTreeSavedStateRegistryOwner(stateOwner)
            setContent {
                MaterialTheme(
                    colorScheme = lightColorScheme(
                        primary = Color(0xFF46785B),
                        surface = Color(0xFFFCFFFB),
                        primaryContainer = Color(0xFFDFF5E5)
                    )
                ) {
                    PetQuickMenu(
                        hasWardrobe = hasWardrobe,
                        onWardrobe = onWardrobe,
                        onInteraction = onInteraction,
                        onClose = onClose
                    )
                }
            }
        }
        val width = px(240).coerceAtMost((safe.width() - px(16)).coerceAtLeast(px(160)))
        val height = px(248).coerceAtMost((safe.height() - px(28)).coerceAtLeast(px(120)))
        val below = y + petH + px(8)
        val top = if (below + height <= safe.bottom) below else y - height - px(8)
        val params = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = (x + petW / 2f - width / 2f).toInt()
                .coerceIn(safe.left, (safe.right - width).coerceAtLeast(safe.left))
            this.y = top.toInt().coerceIn(safe.top, (safe.bottom - height).coerceAtLeast(safe.top))
        }
        try { wm.addView(root, params); view = root }
        catch (_: Exception) { root.disposeComposition() }
    }

    fun dismiss() {
        view?.let { root ->
            runCatching { wm.removeView(root) }
            root.disposeComposition()
        }
        view = null
    }
}

@Composable
private fun PetQuickMenu(
    hasWardrobe: Boolean,
    onWardrobe: () -> Unit,
    onInteraction: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().border(1.dp, Color(0xFFB9DEC6), RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 12.dp,
        color = Color(0xFFFCFFFB)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text("🐾 桌宠设置", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onClose) { Text("✕") }
            }
            Button(onClick = onInteraction, modifier = Modifier.fillMaxWidth()) {
                Text("🍪 生活互动 · 喂食 / 洗澡 / 玩耍")
            }
            OutlinedButton(
                onClick = onWardrobe,
                enabled = hasWardrobe,
                modifier = Modifier.fillMaxWidth()
            ) { Text("🎀 换装 · 形态 / 配件") }
            if (!hasWardrobe) {
                Text("尚无可切换的形态或配件；生活互动仍可使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF68796E))
            }
            Text("按住 1～5 秒，松手打开；持续超过 5 秒关闭桌宠。",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF68796E))
        }
    }
}
