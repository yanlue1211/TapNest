package com.deskpet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.deskpet.data.model.PetInfo

// Six TapNest/SullyOS stitch charts, ordered by theme, then alternate.
internal data class Pattern(val w: Int, val h: Int, val palette: List<Color>, val runs: String)
internal val patterns = listOf(
    Pattern(38, 53, listOf(Color(0xFF748820), Color(0xFFadc04a), Color(0xFFd6dd85), Color(0xFFf3df9b), Color(0xFFba965a)), "HHHHHHHQJRHHHGRIQIQIHHHFRIYSHHHFIQaRHHHFRaRGJHHERbQYGJHFIEYQbRHJHDQKDRbQgEPHAQKCQIQbIYEPHBgIDJcIgHJHHCIQcQgHJHHCJcQgHJHHCRcQIQHGIHERcRHFKYHMcSHEQJHJQIQJcSHAQYBIHJgAiKQaTEYRYHLgEYKQbXRHJhIFYIAgIdRYTHIgCgEhCgIQeSHAIgAgCgBiBgAJXIEQDInnJRJTEYIEPPYHFYIHHHHDQIHHBLYALFKQJQHALQIQiJiJFgQIQHBIQiIkRjLDQIHBJnnIQgYICQIHBInnlIQBQHBImYRnjIQHCKoYQohYLniJQHASiYogYIQZJQnhoIQGJnIQZIYJniJGJiKhIRJYJniJGJiIgIhIRJYJnioJFQInQISJYnjJFYJnQJQInlQIGYJmAQKnlJHALQnnlJHBgIYnnlJHDInnlQJHDInnlJQHDJonnhYQIQHRDJonnYJYBQFJAYCJohYIkIQiQJCQIGIQICIoIhKiQKhJCJGIAJQBKgJgYLBJQJAQAJAIDIRISYNHMTKDZSYUIXWgSaGZAZQagYRYgZRgYRgARYAgHDhEgQDZBZChHHHHHC"),
    Pattern(48, 50, listOf(Color(0xFF257db7), Color(0xFF61afd8), Color(0xFFadd8eb), Color(0xFFf3df9b), Color(0xFFb7a26b)), "HHHHHHHHHHHHHEQJQBKHBTHHHAQKQLHWHHHCKQHBQYDRHHHCIQHTFSYHHHHAYQAQYFQBRHHHHQYHERHHHFQYHAaBYQHCJQBQJHCRfbBYQHCLQKHCYXXQHELHHHBaHHJHHHHHFQIHHHHHHHHHDYRHHHBQMHESYHHGKjKHBRAYQHYHCKYnQIAIQFRZQGaHAQKYiAjYQKFUGYQHAJTnhQJGYQYHAYHKSJjJjYJHCQHQEJTKjJkJHBQYQFQoQCKQISJjZkJHARAQYEQoQCKQIRKmIYgYIQHBSGQDMQLnIgJHHHBPInhJGIQHHCOnYKGYIQHHDOYjYQKHYIQYHHDQIAPLHQYIRYHDLFPLGRYIQYRHBNEPLFRZIQZQHAJQLDIYgQPJEQaIQZQAQGISKCJlLQJCQPLFQISJCJmLhIDPKGYISJBJnKiIEPJHAIRJQYIngQiYIQFOQHBJZLhZngQICfaBaBYQCIQYgJjRmKBYBaFZDYQYQBYLQkIQgIhJRIHdGSDQJQiAgJYIhJgJBQKBdASDQCNYiYJYIhJgQPCYCUFPYhMhJRKCYJDYRBYQYDJEYKjYIiLBYJZIDRYQAQYDJYALQCPJQBYJQJYIGYQFJYIYQAQKDYREIQKZKCQIRHQIYIAJBIQKFYQITMCSZIHJZJBQIRLQKQISIRIQBSBIZIHLBZQPXYBTYBJBQHEXBXXDQISHEaHCXQHYRD"),
    Pattern(39, 53, listOf(Color(0xFFa76416), Color(0xFFe99b15), Color(0xFFf8c545), Color(0xFFf3df9b), Color(0xFFf2a18c), Color(0xFFdb755e), Color(0xFF673b18)), "HHHHHHHHFgQHHHHEYQHHHHEgQHHHFSYRAYQBRHHGVZWYHHEZSBgXYHCgYHSCZSYVYHBRGQYBgZSAgXHBREgQBgQgAQDQYAYQHEUBYQBZAYQHgQHEYRZBQgAYQAYQgHYQHFRCRAgQBZHAgQHHCQBQBQYHHHFQYAYQAZHHFQYGQAgQBQHHGQYHARAYgHHGRHDQgHHDgRYSCKHHERDhRYDIRIoHHCRFRDJYSoGwKoFRFQYDJhRIFoMFRHDJgVIAoIUICSYSHBXViJDhRgHBIXUYiJFRHBwIR5XQiYJBZBRHBJQ4R4T5ShJCRgARHAJoKYgS4R4TJBTHDIjoi4hWIDRHEIniWwEgHBYgAIQniUIoHHQYBIQniYSIQDoToESYBIQnkQIoBRIVDTCRonhQIBoTjSDRDwQIojZQIQIBoRnQIDQYDoQIiTIQDJnRIHBRkYSICSnJHCRjYVAoRYgYlIwHBJkYUIAISYQkRHCJjXJUgYQhRHCRjXXRhQIHCJiXXWHCIRgYXXWHDJgXXXFQYDIXXXIGQYDIXXXFRYSBJQIXXTBgQCZSgAJQJXXRIwBYQERCLRIXWIwBYSDQYCPIUIUJwCYSDYgDMoPMGRHHHHEgQHHHHHA"),
    Pattern(42, 53, listOf(Color(0xFF748820), Color(0xFFadc04a), Color(0xFFd6dd85), Color(0xFFf3df9b), Color(0xFFba965a)), "HHHHHHHHHHHHEKBKHHHHAISISJHHHAYIEIXIDQIHHBYKDIXICQKHHAQKDJVIQCQKHHBYIBQJAIUIQAIQgAQIHHERJQAYJTBITHHDTYDYKQETIHFQYTHAIYHYQJQYIHBLQHHGLHBQJQHHHQKHBLYHHGLHBMHBMHJQIHAQgHBLYiLgGgQGRHAQIRJjJRJGIgEYIHYKiYnYJQEgQEYQHKnlYKYDQDRHInnhIRIQCRCJGIYkAQJlYgQJQJCQIBJQIgEIlMYhYjYKYBIQJQLgDJkJQZQIQiYjJYBLRJQDJlIYRIYJhKjJBQJQAJQIgCImIYJQYJgYIlJBIRIBRDoIQlIYJQYIQngIQCYQCRCQJYlIQaQIYnJQCRCRCJngJRIYnQIYDQICQICJnhKnYQIFQICRCJnnjKGQERBQInnlJEYQEYQCJnnkJERFRCJnniJEgQHIDQInngJgBJYJHQIYCJQiIYjYQgYLCQIQJHAIQDIQiIQjJYgJgIgBYJQYHBRDLgPMCQIQJHBKDJCQYDJYAYCRYHCMQCLYGQKZJHELQIRNYDYNQIHHIQCJSKDKTIHHFIRCLQKQCJHHFIRCQJRKQBYJHHFQJSOTJQHHGQOYQPHHHCgKDKHHHFYKYDYKHHHAgLQIQFQLQIHHCQKQKQHQJQKHHBQNYHBQMHHCQKQHFKHHDYIHHBQIHHHHHHE"),
    Pattern(43, 51, listOf(Color(0xFF257db7), Color(0xFF61afd8), Color(0xFFadd8eb), Color(0xFFf3df9b), Color(0xFFb7a26b), Color(0xFFf4b1a0)), "HHHHHHHHHHHHHHHHHGTHEYQHHGQYBRHDQoHHGQCRHBRogoIHHERZRHBRogoIHFSDUYFZDQoIHEWCSGTCYIDhGYRBYSHDQYRHApFYRCZRYHCTGgwpgERDaRHDRHoQgQogDRBcRHHHRFReRHHAZEpGQIcRENFZRHESaRYCQIQYiQJEZHGYUYCJYhAjYJFQJYHDSBQIYIQmRJQDQMHHKYmYIRJDJRJYHFKjIQiITJDKQJHYEJkIQiIQJQKDMGREJkYjQIQPJQJQFRgQYCQIQiIkYLQKQJRIQGQhRDJgQIQkYIRIQJQiJHBQoQFKQmANkIHBQIHYKmYLlYIQHRCYFQKYkQIQnJHDRFQKQBnlJHCRAQDJhKngZkJHBRAQCJiJQngJkJHCRDJhKjIYiNhJAQHHLQiYIQLYCQLCQHHBIQhJHDJQCQEYTHMHHBYQDRZQYRGJQHHCRCRYCYSHHGRAYRDQYDZRHHFQZSDQYCcRHCLCYBUYDQDcRHAOAJBSYBQCQYBZAaRHYJRIQLGYRBQfYRBYRCJQOFSAQCRdRBYQAQYCOQJHAQCYRbRDSDOAJHRDYVFQGLHUGTHHHCSYHGYSHHAQHHEQBQHHQoQHHDRYQHGRoQHHERHHBQHHHHHHHHHHHG"),
    Pattern(43, 53, listOf(Color(0xFFa76416), Color(0xFFe99b15), Color(0xFFf8c545), Color(0xFFf3df9b), Color(0xFFf2a18c), Color(0xFFdb755e), Color(0xFF673b18)), "HHHHHHHGQgHHHHHAQYHHHHHSYHHHEYQZFSYEZQZgHHZTZgDRDZVYgHESDSgGgSESgHBgRHSEgQYHBQgHAQYHCYQCRHhBgQgGQYHFQARHAhCRFQYHGgRChHCRDYQgBgowqHRBjBRYgRBgRCQYCtHhBjAYVYBgQCQYCgwowogBJwHAgBYVYBgQBRgAgBowogCIQIQHCgVDRAQYAjAwDJSoFwJCTFQAQYAjFIgYRIEMCRGQAQgBhGIhSIQgwISJGhCQAQgHCIgXRAgJFjBQAQYHBXTiJFjBQAQYCZDo5XRhYIoGhCQAQYCRD4R4T5TgIQHhBgQBQYATBQIV4R4UYAVDgQCQYBRCJkQgXXQCgQCYQgFIQj4lXVBYQDQYFJgongXVoYQgDRFJnkXWFRFwIgBiAlXUHQYDMngQIXUHRCIUIXXVYHgRBIXXXTHBYRAIXQIjXUgHCYQYAJWkYXSoHEgQAKUmYXQYHHQYJTngYWgHHAYRoKQnYXHHCRYALXVYCYgHHgQgCwQIRKRJQgDgRHHo0HA0DTHFoxpzEyozoCRHGxoBo1oyoCoxCYHHxgDoyoyhDxHHDygAp3pBgxoHHE330HHG3Bg3HHHCgyExoHHHFoyGxogHHDgqgBgyHAyHHD0hyHCyoBpwgHEo1HF3oHDozHHBo0oHHHHHoxoHHHHHhG")
)

internal enum class NestStyle(val title: String, val swatch: Color) {
    Moon("月眠", Color(0xffa2d6b9)), Sea("海盐", Color(0xff90cce8)), Star("星落", Color(0xffefc275))
}

internal val LocalStyle = staticCompositionLocalOf { NestStyle.Moon }

internal fun readNestStyle(prefs: android.content.SharedPreferences, petId: String?): NestStyle {
    val key = petId?.let { "pet.$it" } ?: "default"
    val name = prefs.getString(key, prefs.getString("default", null))
    return NestStyle.entries.find { it.name == name } ?: NestStyle.Moon
}

@Composable
internal fun PetTheme(petId: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nest_appearance", 0) }
    val key = petId?.let { "pet.$it" } ?: "default"
    fun read() = readNestStyle(prefs, petId)
    var style by remember(key) { mutableStateOf(read()) }
    DisposableEffect(key) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key || changed == "default") style = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        style = read()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    CompositionLocalProvider(LocalStyle provides style, LocalPick provides { next ->
        prefs.edit().putString(key, next.name).apply()
        style = next
    }) { com.deskpet.ui.theme.DeskPetTheme(content = content) }
}

private val LocalPick = staticCompositionLocalOf<(NestStyle) -> Unit> { {} }

@Composable
internal fun Embroidery(modifier: Modifier, alternate: Boolean = false) {
    val chart = patterns[LocalStyle.current.ordinal + if (alternate) 3 else 0]
    Spacer(modifier.drawWithCache {
        val unit = minOf(size.width / chart.w, size.height / chart.h)
        val dx = (size.width - unit * chart.w) / 2
        val dy = (size.height - unit * chart.h) / 2
        val paths = chart.palette.map { Path() }
        var index = 0
        for (ch in chart.runs) {
            val code = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".indexOf(ch)
            repeat((code and 7) + 1) {
                val x = dx + (index % chart.w + .17f) * unit
                val y = dy + (index / chart.w + .17f) * unit
                val d = .66f * unit
                paths.getOrNull((code shr 3) - 1)?.apply {
                    moveTo(x,y); lineTo(x+d,y+d)
                    moveTo(x+d,y); lineTo(x,y+d)
                }
                index++
            }
        }
        val stitch = Stroke(width = .36f * unit, cap = StrokeCap.Round)
        onDrawBehind { paths.forEachIndexed { i, path -> drawPath(path, chart.palette[i], style = stitch) } }
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StyleButton(name: String?) {
    var open by remember(name) { mutableStateOf(false) }
    val pick = LocalPick.current
    val style = LocalStyle.current
    TextButton(onClick = { open = true }) {
        Box(Modifier.size(14.dp).background(style.swatch, RoundedCornerShape(50)))
        Text(" 主题")
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(name?.let { "$it 的主题" } ?: "默认主题", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NestStyle.entries.forEach { candidate ->
                    Surface(onClick = { pick(candidate); open = false }, modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp), color = candidate.swatch.copy(alpha = .24f)) {
                        Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            CompositionLocalProvider(LocalStyle provides candidate) { Embroidery(Modifier.size(68.dp)) }
                            Text(if (style == candidate) "✓ ${candidate.title}" else candidate.title)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PetScene(pet: PetInfo, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val style = LocalStyle.current
    Box(modifier.clip(RoundedCornerShape(22.dp)).background(Brush.verticalGradient(listOf(c.primaryContainer, c.surface)))
        .drawWithCache {
            val w = size.width
            val h = size.height
            val curve = Path().apply {
                moveTo(0f,h*.81f)
                cubicTo(w*.32f,h*.55f,w*.65f,h*1.08f,w,h*.68f)
                lineTo(w,h); lineTo(0f,h); close()
            }
            val star = Path().apply {
                for (i in 0..9) {
                    val a = Math.PI * (.2*i - .5)
                    val r = if (i%2==0) 11.dp.toPx() else 5.dp.toPx()
                    val x = w*.17f + kotlin.math.cos(a).toFloat()*r
                    val y = h*.21f + kotlin.math.sin(a).toFloat()*r
                    if (i==0) moveTo(x,y) else lineTo(x,y)
                }
                close()
            }
            onDrawBehind {
                drawPath(curve, style.swatch.copy(alpha = .35f))
                val light = Color(0xffffe3a2)
                when (style) {
                    NestStyle.Moon -> {
                        drawCircle(light, 11.dp.toPx(), Offset(.17f*w,.21f*h))
                        drawCircle(c.primaryContainer, 10.dp.toPx(), Offset(.17f*w+4.dp.toPx(),.21f*h-4.dp.toPx()))
                    }
                    NestStyle.Star -> drawPath(star,light)
                    NestStyle.Sea -> for(i in 0..2) drawCircle(Color.White.copy(.85f), (3+i*2).dp.toPx(),
                        Offset((.12f+i*.06f)*w,(.35f-i*.1f)*h), style=Stroke(1.dp.toPx()))
                }
                for (i in 1..4) {
                    val p = Offset(w*(.69f + i*.055f),h*(.14f + (i*3%5)*.075f))
                    val d = (i%3+1).dp.toPx()
                    drawLine(c.primary.copy(.45f),p-Offset(d,0f),p+Offset(d,0f),1.dp.toPx())
                    drawLine(c.primary.copy(.45f),p-Offset(0f,d),p+Offset(0f,d),1.dp.toPx())
                }
                drawOval(c.primary.copy(.13f), Offset(w*.29f,h*.83f), Size(w*.42f,h*.065f))
            }
        }, contentAlignment = Alignment.Center) { key(pet.id) { PetPreview(pet) } }
}

@Composable
internal fun FoldRow(title: String, open: Boolean, toggle: () -> Unit) {
    Surface(onClick = toggle, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(if (open) "收起  −" else "展开  ＋", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Fixed action illustrations also work on devices without recent emoji fonts. */
@Composable
internal fun ActionIcon(action: com.deskpet.data.CompanionAction) {
    androidx.compose.foundation.Canvas(Modifier.size(28.dp)) {
        val u = size.minDimension / 28f
        val edge = Stroke(1.4f*u, cap = StrokeCap.Round)
        fun point(x: Float, y: Float) = Offset(x*u, y*u)
        when (action) {
            com.deskpet.data.CompanionAction.FEED -> {
                drawCircle(Color(0xffffd392), 11*u)
                drawCircle(Color(0xff935833), 11*u, style = edge)
                for (p in listOf(point(9f,10f),point(17f,8f),point(14f,15f),point(9f,19f),point(20f,17f)))
                    drawCircle(Color(0xff955b37), 1.6f*u, p)
            }
            com.deskpet.data.CompanionAction.BATH -> {
                fun bubble(x: Float, y: Float, r: Float) {
                    drawCircle(Color(0xffbbebff),r*u,point(x,y))
                    drawCircle(Color(0xff347b9f),r*u,point(x,y),style=edge)
                    drawCircle(Color.White,r*u*.22f,point(x-r*.32f,y-r*.32f))
                }
                bubble(10f,17f,8f)
                bubble(20f,7f,4.5f)
                bubble(23f,20f,2.6f)
            }
            com.deskpet.data.CompanionAction.PLAY -> {
                drawCircle(Color(0xfff9b7cb),10*u,point(13f,14f))
                val thread = Color(0xffa34f6e)
                drawCircle(thread,10*u,point(13f,14f),style=edge)
                val yarn = Path().apply {
                    moveTo(4*u,17*u); cubicTo(6*u,12*u,11*u,8*u,18*u,6*u)
                    moveTo(6*u,20*u); cubicTo(8*u,15*u,13*u,11*u,21*u,9*u)
                    moveTo(11*u,15*u); quadraticBezierTo(13*u,20*u,18*u,22*u)
                    moveTo(15*u,12*u); cubicTo(20*u,23*u,25*u,17*u,26*u,24*u)
                }
                drawPath(yarn,thread,style=edge)
            }
        }
    }
}
