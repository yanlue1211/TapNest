package com.deskpet.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.deskpet.engine.TapNestFormCollection
import com.deskpet.engine.TapNestForms

/** Small no-keyboard overlay: accessory list follows each pet's actual added PNG layers. */
internal class FormFloatingPanel(
    private val context: Context,
    private val wm: WindowManager,
    private val lifecycleOwner: LifecycleOwner,
    private val vmOwner: ViewModelStoreOwner,
    private val stateOwner: SavedStateRegistryOwner
) {
    private var view: ComposeView? = null
    private fun px(dp: Int) = (dp * context.resources.displayMetrics.density).toInt()

    fun show(petId: String, forms: TapNestFormCollection, x: Float, y: Float, petW: Int, petH: Int,
             bounds: Rect, onForm: (String) -> Unit, onPart: (String, String?) -> Unit,
             onClose: () -> Unit) {
        dismiss()
        val root = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(vmOwner)
            setViewTreeSavedStateRegistryOwner(stateOwner)
            setContent {
                com.deskpet.ui.PetTheme(petId) { FormMenu(petId, forms, onForm, onPart, onClose) }
            }
        }
        val width = px(266).coerceAtMost(bounds.width() - px(20))
        val height = px(368).coerceAtMost(bounds.height() - px(28))
        val gap = px(10)
        val centerX = x + petW / 2f
        val desiredX = centerX - width / 2f
        // Prefer underneath, but never cover the pet's head near the bottom edge.
        val below = y + petH + gap
        val top = if (below + height <= bounds.bottom) below else y - height - gap
        val params = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = desiredX.toInt().coerceIn(bounds.left + px(5),
                (bounds.right - width - px(5)).coerceAtLeast(bounds.left + px(5)))
            this.y = top.toInt().coerceIn(bounds.top + px(5),
                (bounds.bottom - height - px(5)).coerceAtLeast(bounds.top + px(5)))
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
internal fun FormMenu(
    petId: String,
    forms: TapNestFormCollection,
    onForm: (String) -> Unit,
    onPart: (String, String?) -> Unit,
    onClose: () -> Unit
) {
    val active = forms.forms.firstOrNull { it.id == forms.activeFormId } ?: forms.forms.first()
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(max = 368.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 12.dp, color = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val parts = remember(forms) { TapNestForms.availableParts(forms) }
            var category by remember(forms) { mutableStateOf<String?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("小衣橱", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onClose) { Text("关闭") }
            }
            if (parts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(category == null, { category = null }, { Text("整套") })
                for (part in parts) FilterChip(category == part.id, { category = part.id }, { Text(part.label) })
            }
            val cat = category
            val choices = remember(cat, forms) {
                forms.forms.filter { form -> cat == null || form.rig.layers.any {
                    it.frameOwner == null && it.image.isNotBlank() && TapNestForms.category(it) == cat
                } }
            }
            val selected = if (cat == null) active.id else forms.overrides[cat]
                ?: active.id.takeIf { id -> choices.any { it.id == id } } ?: "none"
            key(cat) {
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (cat != null) item { OutfitRow("不佩戴", selected == "none") { onPart(cat, "none") } }
                    items(choices, key = { it.id }) { form ->
                        val layer = form.rig.layers.firstOrNull {
                            it.image.isNotBlank() && it.frameOwner == null &&
                                if (cat == null) it.id == "body" else TapNestForms.category(it) == cat
                        }
                        OutfitRow(form.name, selected == form.id, petId, layer?.image) {
                            if (cat == null) onForm(form.id) else onPart(cat, form.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutfitRow(name: String, selected: Boolean, petId: String = "", fileName: String? = null, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = choose, shape = RoundedCornerShape(14.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (fileName != null && com.deskpet.engine.TapNestFormAssets.safe(fileName)) {
                val root = LocalContext.current.filesDir
                val icon by produceState<android.graphics.Bitmap?>(null, petId, fileName) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val pets = java.io.File(root, "pets").canonicalFile
                            val folder = java.io.File(pets, petId).canonicalFile
                            val file = java.io.File(folder, fileName).canonicalFile
                            if (folder.parentFile != pets || file.parentFile != folder) return@runCatching null
                            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeFile(file.path, opts)
                            if (opts.outWidth !in 1..4096 || opts.outHeight !in 1..4096) return@runCatching null
                            opts.inJustDecodeBounds = false
                            opts.inSampleSize = 1
                            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 96) opts.inSampleSize *= 2
                            android.graphics.BitmapFactory.decodeFile(file.path, opts)
                        }.getOrNull()
                    }
                }
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    icon?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(name, Modifier.weight(1f))
            if (selected) Text("✓", color = colors.primary)
        }
    }
}
