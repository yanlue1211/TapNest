package com.deskpet.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Text
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.deskpet.engine.*
import com.deskpet.data.model.PetInfo
import com.deskpet.data.model.PetType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NestInteractionTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    // Synthetic local test pets use the bundled stitch charts. No user files are captured.
    private fun fixture(index: Int): java.io.File {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = java.io.File(context.cacheDir, "sample-$index.png")
        val chart = patterns[index]
        val bitmap = android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        var cell = 0
        for (ch in chart.runs) {
            val code = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".indexOf(ch)
            repeat((code and 7) + 1) {
                val x = 128f + (cell % chart.w - chart.w / 2f) * 4.6f
                val y = 128f + (cell / chart.w - chart.h / 2f) * 4.6f
                if (code >= 8) {
                    paint.color = chart.palette[(code shr 3) - 1].toArgb()
                    canvas.drawLine(x,y,x+3f,y+3f,paint)
                    canvas.drawLine(x+3f,y,x,y+3f,paint)
                }
                cell++
            }
        }
        check(cell == chart.w * chart.h)
        file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        return file
    }

    private fun snapshot(name: String) {
        val directory = java.io.File("build/reports/nest-ui").apply { mkdirs() }
        // Robolectric has no hardware frame-commit callback for PixelCopy.
        val bitmap = ui.runOnIdle {
            val view = ui.activity.findViewById<android.view.View>(android.R.id.content)
            android.graphics.Bitmap.createBitmap(view.width, view.height,
                android.graphics.Bitmap.Config.ARGB_8888).also {
                view.draw(android.graphics.Canvas(it))
            }
        }
        java.io.File(directory, "$name.png").outputStream().use {
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun homeHasDirectCompanionControls() {
        val pet = PetInfo(id = "home", displayName = "点点", spritesheetPath = fixture(4).path, type = PetType.PNG)
        val other = fixture(2).path
        var room = ""
        ui.setContent {
            PetTheme(pet.id) {
                PetListScreen(listOf(pet, pet.copy(id = "pal", displayName = "团团", spritesheetPath = other)), false, pet.id, false, 1f,
                    {}, {}, {}, {}, {}, {}, onManageCompanion = { room = it.id })
            }
        }
        ui.onNodeWithText("开启陪伴").assertIsDisplayed()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("点点").fetchSemanticsNodes().isNotEmpty() }
        snapshot("home")
        ui.onNodeWithText("伙伴小屋").performClick()
        ui.runOnIdle { org.junit.Assert.assertEquals("home", room) }
    }

    @Test fun changingCompanionRestoresOwnStyle() {
        val id = mutableStateOf("first")
        ui.setContent {
            PetTheme(id.value) {
                androidx.compose.foundation.layout.Column {
                    StyleButton(id.value)
                    Text("当前" + LocalStyle.current.title)
                }
            }
        }
        ui.onNodeWithText("主题", substring = true).performClick()
        ui.onNodeWithText("海盐").performClick()
        ui.onNodeWithText("当前海盐").assertIsDisplayed()
        ui.runOnIdle { id.value = "second" }
        ui.onNodeWithText("当前月眠").assertIsDisplayed()
        ui.runOnIdle { id.value = "first" }
        ui.onNodeWithText("当前海盐").assertIsDisplayed()
    }

    @Test fun roomKeepsEditingOutOfPlayAndConfirmsRemoval() {
        val pet = PetInfo(id = "room", displayName = "伙伴", spritesheetPath = fixture(4).path, type = PetType.PNG)
        ui.setContent { PetTheme(pet.id) { CompanionScreen(pet) {} } }
        ui.onNodeWithText("主题", substring = true).performClick()
        ui.onNodeWithText("海盐").performClick()
        ui.onNodeWithText("使用 小饼干").assertIsDisplayed()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("伙伴").fetchSemanticsNodes().isNotEmpty() }
        snapshot("room")
        ui.onNodeWithText("道具名称").assertDoesNotExist()
        ui.onNodeWithText("动画速度").assertDoesNotExist()
        ui.onAllNodesWithText("编辑")[0].performClick()
        ui.onNodeWithText("删除道具").performScrollTo().performClick()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("使用 小饼干").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("收起").performClick()
        ui.onNodeWithText("删除道具").assertDoesNotExist()
        ui.onNodeWithText("洗澡").performScrollTo().performClick()
        ui.onNodeWithText("使用 泡泡浴").assertExists()
        ui.onNodeWithText("使用 小饼干").assertDoesNotExist()
    }

    @Test fun wardrobeShowsOnlyAvailablePartsAndKeepsHideChoice() {
        val folder = java.io.File(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().filesDir,
            "pets/closet").also { it.mkdirs() }
        fixture(4).copyTo(java.io.File(folder, "body.png"), overwrite = true)
        fixture(5).copyTo(java.io.File(folder, "other.png"), overwrite = true)
        val rig = TapNestRig(canvasWidth = 256, canvasHeight = 256,
            layers = listOf(TapNestLayer("body", "body.png"), TapNestLayer(id = "tail", image = "tail.png")))
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("nest_appearance", 0).edit().putString("pet.closet", "Star").apply()
        val forms = TapNestFormCollection(forms = listOf(TapNestForm("default", "日常", rig),
            TapNestForm("other", "另一套", rig.copy(layers = listOf(TapNestLayer("body", "other.png"))))))
        var choice = ""
        ui.setContent {
            PetTheme("closet") {
                com.deskpet.overlay.FormMenu("closet", forms, {}, { part, source -> choice = "$part/$source" }, {})
            }
        }
        snapshot("wardrobe")
        ui.onNodeWithText("尾巴").performClick()
        ui.onNodeWithText("翅膀").assertDoesNotExist()
        ui.onNodeWithText("另一套").assertDoesNotExist()
        ui.onNodeWithText("不佩戴").performClick()
        ui.runOnIdle { org.junit.Assert.assertEquals("tail/none", choice) }
        ui.onNodeWithText("整套").performClick()
        ui.onNodeWithText("另一套").assertIsDisplayed()
    }

    @Test fun preciseValueRequiresValidNumberAndExplicitApply() {
        val uri = android.net.Uri.fromFile(fixture(1))
        var applied = 0f
        ui.setContent {
            PetTheme("rig") {
                androidx.compose.material3.Surface {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        LayeredRigPreview(TapNestRig(canvasWidth = 256, canvasHeight = 256,
                            layers = listOf(TapNestLayer("body", "body.png"))),
                            mapOf("body" to uri), "body", RigPreviewMode.POSITION, 0,
                            onSelectLayer = {}, onDragLayer = { _, _ -> }, onSetPivot = { _, _ -> },
                            onSetBone = { _, _, _ -> }, onSelectBone = {})
                        BindingSlider("角度", 0f, -10f, 10f) { applied = it }
                    }
                }
            }
        }
        ui.mainClock.advanceTimeBy(120)
        snapshot("editor-controls")
        ui.onNodeWithText("✎", substring = true).performClick()
        val field = ui.onNode(hasSetTextAction())
        field.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) {
            it(androidx.compose.ui.text.AnnotatedString("11"))
        }
        ui.onNodeWithText("应用").assertIsNotEnabled()
        field.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) {
            it(androidx.compose.ui.text.AnnotatedString("-2.5"))
        }
        ui.onNodeWithText("应用").performClick()
        ui.runOnIdle { org.junit.Assert.assertEquals(-2.5f, applied, 0f) }
    }
}
