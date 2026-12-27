package com.deskpet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deskpet.data.FileManager
import com.deskpet.data.PetRepository
import com.deskpet.data.SamplePetLoader
import com.deskpet.overlay.OverlayState
import com.deskpet.overlay.PetOverlayService
import com.deskpet.ui.ImportScreen
import com.deskpet.ui.PetListScreen
import com.deskpet.ui.PetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 全屏沉浸：内容延伸到状态栏后面（主题里只改图标明暗不够，
        // 必须在 DecorView 建立前调用，否则低版本系统仍是老式实色状态栏）
        enableEdgeToEdge()
        setContent { App((application as DeskPetApp).petRepository) }
    }

    private fun startOverlay(petId: String) {
        // 记录"用户想看宠物"的意图：进程被系统/ROM 杀掉后没有任何回调，
        // 下次打开 App 就靠这个标志自动恢复（主动关闭会写 false）
        (application as DeskPetApp).petRepository.setOverlayAutoResumeAsync(true)
        startService(
            Intent(this, PetOverlayService::class.java)
                .putExtra(PetOverlayService.EXTRA_PET_ID, petId)
        )
    }

    private fun stopOverlay() {
        // 用户主动关闭：清掉恢复意图，之后打开 App 不再自动拉起
        (application as DeskPetApp).petRepository.setOverlayAutoResumeAsync(false)
        stopService(Intent(this, PetOverlayService::class.java))
    }

    @Composable
    private fun App(repo: PetRepository) {
        val sc = rememberCoroutineScope()
        var showImport by remember { mutableStateOf(false) }
        var showLayeredEditor by remember { mutableStateOf(false) }
        var editingPetId by remember { mutableStateOf<String?>(null) }
        var editingFormId by remember { mutableStateOf<String?>(null) }
        var creatingFirstForm by remember { mutableStateOf(false) }
        var pendingStart by remember { mutableStateOf(false) }
        var showHelp by remember { mutableStateOf(false) }
        val petList by repo.getAllPets().collectAsStateWithLifecycle(emptyList())
        val companionSettingsId by OverlayState.settingsPetId.collectAsStateWithLifecycle()
        // 列表首帧未到时保持"加载中"，避免"还没有宠物"空状态在启动瞬间闪现
        val petListReady by remember { repo.getAllPets().map { true } }.collectAsStateWithLifecycle(false)
        val rawActiveId by repo.getActivePetId().collectAsStateWithLifecycle(null)
        // 删除宠物后仓库里会写入空串，统一当成"没有选中"
        val activeId = rawActiveId?.takeIf { it.isNotEmpty() }
        // 三态：null = 尚未读到 DataStore 的真实值。
        // 不能用 true 当初始值——磁盘读取需要几十毫秒，非首次启动时引导弹窗会
        // 先渲染几帧再消失，表现为每次冷启动"闪一下窗口"
        val isFirstLaunchFlow = remember { repo.isFirstLaunch().map { it as Boolean? } }
        val isFirstLaunch by isFirstLaunchFlow.collectAsStateWithLifecycle(null)
        val overlayRunning by OverlayState.running.collectAsStateWithLifecycle()
        // 缩放值以仓库中保存的值为准，否则重进应用/切换宠物后滑块位置会错
        val curScale = petList.find { it.id == activeId }?.scale ?: 1f
        LaunchedEffect(Unit) { SamplePetLoader.loadSamplePets(this@MainActivity, repo) }

        // Android 13+ 前台服务通知需要运行时权限，否则通知栏看不到"正在运行"
        val notifPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { /* 拒绝也不影响悬浮窗，只是看不到常驻通知 */ }

        fun requestNotificationPermissionIfNeeded() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val granted = ContextCompat.checkSelfPermission(
                this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // 从设置页返回后自动重试开启（用 rememberUpdatedState 读取最新值，
        // 否则 effect 只创建一次，捕获到的 activeId 还停留在首次组合时的 null）
        val latestActiveId by rememberUpdatedState(activeId)
        val latestPendingStart by rememberUpdatedState(pendingStart)
        val latestRunning by rememberUpdatedState(overlayRunning)
        val autoResume by repo.overlayAutoResume().collectAsStateWithLifecycle(false)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    // 用户在系统设置里撤销了「显示在其他应用上层」：窗口已被系统移除，
                    // 但前台服务还活着、OverlayState 仍是"运行中"、通知栏还写着"正在运行"。
                    // 回到前台时校准一次，顺手清掉自动恢复意图（下次冷启动不该把宠物
                    // 拉回来——没有权限，拉起来也只能立刻失败）。
                    if (latestRunning && !Settings.canDrawOverlays(this@MainActivity)) {
                        stopOverlay()
                    }
                    if (latestPendingStart) {
                        // 无论授权与否都清掉待启动标记：
                        //  - 已授权 → 立即续上开启流程
                        //  - 未授权 → 用户放弃了这次操作，不清掉的话之后任何一次授权
                        //    （哪怕与本次操作无关）都会让宠物"凭空出现"
                        pendingStart = false
                        if (Settings.canDrawOverlays(this@MainActivity)) {
                            latestActiveId?.let {
                                requestNotificationPermissionIfNeeded()
                                startOverlay(it)
                            }
                        }
                    }
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }

        // 自动恢复必须状态驱动、不能绑 ON_RESUME 事件：autoResume 标志从
        // DataStore 异步加载（初始 false），冷启动时 ON_RESUME 可能抢在
        // 值送达之前触发——表现为偶发"打开 App 宠物没回来，再切一次才回"。
        // 状态驱动则值一到、条件齐即恢复，与到达时机无关。
        // consumed 防重复：startService 后服务加载素材需要几百毫秒才报告
        // running=true，此窗口内 autoResume 已变 true 而条件仍满足，无保护
        // 会重复 startService 导致同宠物重载闪烁。标志变 false（主动关闭）
        // 时重置，下次开启仍可恢复。
        val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
        var autoResumeConsumed by remember { mutableStateOf(false) }
        LaunchedEffect(
            lifecycleState, autoResume, overlayRunning, pendingStart, activeId
        ) {
            if (!autoResume) autoResumeConsumed = false
            if (!autoResumeConsumed && autoResume && !overlayRunning && !pendingStart &&
                lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
                Settings.canDrawOverlays(this@MainActivity)
            ) {
                activeId?.let {
                    autoResumeConsumed = true
                    startOverlay(it)
                }
            }
        }

        val themeOwner = companionSettingsId ?: editingPetId?.takeIf { showLayeredEditor } ?: activeId
        PetTheme(themeOwner) {
            if (isFirstLaunch == true || showHelp) {
                WelcomeGuide {
                    // 只有真正的首次启动弹窗才清除首次标记；从 ❓ 按钮打开的帮助不应碰这个状态
                    if (isFirstLaunch == true) sc.launch {
                        // 首次标记写失败（磁盘满等）不能闪退，下次启动重弹欢迎页可接受
                        runCatching { repo.setFirstLaunchDone() }
                            .onFailure { Log.e("MainActivity", "setFirstLaunchDone failed", it) }
                    }
                    showHelp = false
                }
            }

            if (companionSettingsId != null && petList.any { it.id == companionSettingsId }) {
                com.deskpet.ui.CompanionScreen(
                    pet = petList.first { it.id == companionSettingsId },
                    onBack = { OverlayState.closeCompanion() }
                )
            } else if (showLayeredEditor) {
                val editingPet = petList.firstOrNull { it.id == editingPetId }
                if (editingPet == null && !creatingFirstForm) {
                    com.deskpet.ui.NewPetFormsEntry(
                        onCreateFirst = { creatingFirstForm = true },
                        onBack = {
                            showLayeredEditor = false
                            showImport = true
                        }
                    )
                } else if (editingPet != null && editingFormId == null) {
                    com.deskpet.ui.LayeredFormManager(
                        pet = editingPet,
                        onEdit = { editingFormId = it },
                        onChanged = {
                            if (OverlayState.petId.value == editingPet.id) startOverlay(editingPet.id)
                        },
                        onBack = {
                            showLayeredEditor = false
                            editingPetId = null
                            editingFormId = null
                        }
                    )
                } else {
                    com.deskpet.ui.LayeredPetEditor(
                        petRepository = repo,
                        editingPet = editingPet,
                        formId = editingFormId,
                        onCreated = { pet ->
                            val wasEdit = editingPetId != null
                            sc.launch {
                                if (!wasEdit) repo.setActivePet(pet.id)
                                creatingFirstForm = false
                                showImport = false
                                // New pets land on the form manager; existing pets return to it.
                                editingPetId = pet.id
                                editingFormId = null
                                if (wasEdit && OverlayState.petId.value == pet.id) startOverlay(pet.id)
                            }
                        },
                        onBack = {
                            if (editingFormId != null) editingFormId = null
                            else if (editingPet == null) creatingFirstForm = false
                            else {
                                showLayeredEditor = false
                                showImport = editingPetId == null
                                editingPetId = null
                            }
                        }
                    )
                }
            } else if (showImport) {
                ImportScreen(
                    repo,
                    { showImport = false },
                    { showImport = false },
                    onCreateLayered = { showImport = false; creatingFirstForm = false; showLayeredEditor = true }
                )
            } else {
                PetListScreen(
                    petList = petList,
                    isLoading = !petListReady,
                    activePetId = activeId,
                    isOverlayRunning = overlayRunning,
                    curScale = curScale,
                    onPetSelected = { id ->
                        // 写盘失败（存储异常/磁盘满）不闪退：UI 由数据流驱动，写失败列表不变
                        sc.launch { runCatching { repo.setActivePet(id) }
                            .onFailure { Log.e("MainActivity", "setActivePet failed", it) } }
                        // 已经显示中就直接切换，不用先关再开
                        if (overlayRunning && OverlayState.petId.value != id) startOverlay(id)
                    },
                    onStartOverlay = {
                        activeId?.let {
                            if (Settings.canDrawOverlays(this@MainActivity)) {
                                requestNotificationPermissionIfNeeded()
                                startOverlay(it)
                            } else {
                                pendingStart = true
                                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    "package:${this@MainActivity.packageName}".toUri())
                                startActivity(intent)
                            }
                        }
                    },
                    onStopOverlay = { stopOverlay() },
                    onImportClick = { showImport = true },
                    onEditLayered = { pet ->
                        editingPetId = pet.id
                        editingFormId = null
                        showImport = false
                        showLayeredEditor = true
                    },
                    onManageCompanion = { pet -> OverlayState.openCompanion(pet.id) },
                    onDeletePet = { id ->
                        sc.launch {
                            try {
                                val pet = repo.getPet(id)
                                if (OverlayState.petId.value == id) stopOverlay()
                                repo.deletePet(id)
                                withContext(Dispatchers.IO) {
                                    pet?.let { FileManager(this@MainActivity).deletePet(it) }
                                    com.deskpet.data.CompanionStore(this@MainActivity).delete(id)
                                }
                            } catch (e: Exception) {
                                // 删除失败不闪退：列表不变、文件残留可下次再删
                                Log.e("MainActivity", "deletePet failed", e)
                                Toast.makeText(this@MainActivity, "删除失败：${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onScaleChange = { s ->
                        activeId?.let {
                            sc.launch { runCatching { repo.setScale(it, s) }
                                .onFailure { e -> Log.e("MainActivity", "setScale failed", e) } }
                        }
                    },
                    onSaveDialogues = { id, enabled, lines ->
                        sc.launch {
                            try {
                                repo.setTapDialogues(id, enabled, lines)
                            } catch (e: Exception) {
                                Log.e("MainActivity", "setTapDialogues failed", e)
                                Toast.makeText(this@MainActivity, "保存台词失败：${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onExportPet = { pet ->
                        sc.launch {
                            try {
                                val fm = FileManager(this@MainActivity)
                                val zip = withContext(Dispatchers.IO) { fm.exportPetToZip(pet) }
                                if (zip != null) fm.shareZip(zip)
                                else Toast.makeText(this@MainActivity, "导出失败", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                // 分享目标缺失（ActivityNotFoundException）等也不闪退
                                Log.e("MainActivity", "export failed", e)
                                Toast.makeText(this@MainActivity, "导出失败：${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onBackupAll = {
                        sc.launch {
                            try {
                                val fm = FileManager(this@MainActivity)
                                val zip = withContext(Dispatchers.IO) { fm.exportAllToZip(petList) }
                                if (zip != null) fm.shareZip(zip)
                                else Toast.makeText(this@MainActivity, "备份失败", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Log.e("MainActivity", "Backup crash", e)
                                Toast.makeText(this@MainActivity, "出错：${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onShowHelp = { showHelp = true }
                )
            }
        }
    }

    @Composable
    private fun WelcomeGuide(onDismiss: () -> Unit) {
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("🐾 欢迎来到点点栖", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // 权限
                    Text("📌 权限说明", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text("点击「开启」后如提示需悬浮窗权限，请允许。各手机路径不同，通常：设置 → 应用 → 点点栖 → 显示在其他应用上层")

                    Spacer(Modifier.height(12.dp))

                    // 操作
                    Text("🖐 操作方式", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text("• 点击 PNG/GIF 宠物 = 轻轻弹跳\n• 点击 Codex 宠物 = 招手\n• 长按拖拽 = 移动位置\n• Codex 宠物拖拽方向 = 切换动作\n• 双指捏合 = 快速缩放\n• 界面滑块 = 精确控制大小")

                    Spacer(Modifier.height(12.dp))

                    // 导入
                    Text("📦 导入你自己画的宠物", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text("点点栖不自带人物图片，所有素材由你从手机本地导入。\n1. 点击「导入宠物」\n2. 选择「自绘 PNG」导入一张透明底立绘\n3. 也可以导入 GIF 或 Codex Pet 素材包")

                    Spacer(Modifier.height(8.dp))
                    Text("从哪里下载 Codex 宠物？", fontWeight = FontWeight.Bold)
                    Text(buildAnnotatedString {
                        append("👉 ")
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)) {
                            append("codexpet.xyz")
                        }
                    }, modifier = Modifier.clickable {
                        // 无可用浏览器的设备（定制 ROM/受限工作资料）会抛 ActivityNotFoundException
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, "https://codexpet.xyz/".toUri()))
                        }.onFailure {
                            Toast.makeText(ctx, "未找到可用的浏览器", Toast.LENGTH_SHORT).show()
                        }
                    })
                    Text(buildAnnotatedString {
                        append("👉 ")
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)) {
                            append("github.com/Codexdei/petdex")
                        }
                    }, modifier = Modifier.clickable {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/Codexdei/petdex".toUri()))
                        }.onFailure {
                            Toast.makeText(ctx, "未找到可用的浏览器", Toast.LENGTH_SHORT).show()
                        }
                    })

                    Spacer(Modifier.height(12.dp))

                    // 提示
                    Text("💡 小提示", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text("• 每位伙伴的位置和大小独立保存\n• 长按角色卡片可重新编辑或删除\n• 分层角色的上半部按住并左右划动，可以摸摸头\n• 点开底部控制区可调大小、导入和备份\n• 划掉本应用不影响悬浮显示，关闭请用通知栏或控制区\n• 不联网、不调用 AI；数据留在手机本地")

                    Spacer(Modifier.height(8.dp))

                    // 部分国产 ROM 会把前台服务一起清掉，给用户自救路径
                    Text("⚠️ 小米/OPPO/vivo 等机型注意", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(4.dp))
                    Text("部分手机系统在「清理后台」时会连同宠物一起关闭（系统限制，所有悬浮窗应用都一样）。解决办法：\n1. 最近任务界面长按/下拉本应用卡片，点 🔒 锁定\n2. 设置 → 应用 → 点点栖 → 省电策略选「无限制」\n3. 允许「自启动」\n万一宠物被清掉，重新打开本应用会自动恢复。")
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } }
        )
    }
}
