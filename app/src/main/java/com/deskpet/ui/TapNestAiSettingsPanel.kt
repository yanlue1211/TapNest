package com.deskpet.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.deskpet.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * All new editing tools are ONLY visible in the separately enabled ordinary API mode.
 * The original pet controls, fixed phrases and interactions remain unchanged when off.
 */
@Composable
fun TapNestAiSettingsPanel(petId: String) {
    val context = LocalContext.current
    val store = remember(context) { TapNestAiStore(context) }
    val scope = rememberCoroutineScope()
    var settings by remember(petId) { mutableStateOf(store.getSettings(petId)) }
    var state by remember(petId) { mutableStateOf(store.getMemory(petId)) }
    var tab by remember(petId) { mutableIntStateOf(if (settings.chat.configured()) 0 else 4) }
    var importJson by remember(petId) { mutableStateOf("") }
    var importExpanded by remember { mutableStateOf(false) }
    var summaryExpanded by remember { mutableStateOf(false) }
    var selectedBook by remember(petId) { mutableStateOf<String?>(null) }
    var deleteBook by remember(petId) { mutableStateOf<String?>(null) }
    var deleteMemory by remember(petId) { mutableStateOf<String?>(null) }
    var editingMemory by remember(petId) { mutableStateOf<String?>(null) }
    var editingText by remember(petId) { mutableStateOf("") }
    var newMemory by remember(petId) { mutableStateOf("") }
    var memLimit by remember(petId) { mutableIntStateOf(20) }
    var chatInput by remember(petId) { mutableStateOf("") }
    var chatBusy by remember(petId) { mutableStateOf(false) }
    var chatShowCount by remember(petId) { mutableIntStateOf(16) }
    var memoryBusy by remember(petId) { mutableStateOf(false) }
    var chatError by remember(petId) { mutableStateOf("") }
    var manualKeepRecent by remember(petId) { mutableIntStateOf(settings.memory.keepRecent) }
    var manualSummarizing by remember(petId) { mutableStateOf(false) }
    var manualConfirm by remember(petId) { mutableStateOf(false) }
    var manualProgress by remember(petId) { mutableStateOf("") }
    val clock = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    fun refresh() { state = store.getMemory(petId) }
    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // Save drafts locally so switching away from this panel doesn't silently drop text.
    LaunchedEffect(petId, settings) {
        delay(350)
        try { withContext(Dispatchers.IO) { store.saveSettings(petId, settings) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { notify("AI 配置保存失败：" + (e.message ?: "未知错误")) }
    }

    fun saveNow() {
        val snapshot = settings
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.saveSettings(petId, snapshot) }
                notify("本地 API 设置已保存")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify(e.message ?: "保存失败") }
        }
    }

    fun indexMemory(m: TapNestMemory) {
        if (!settings.embedding.configured()) return
        val endpoint = settings.embedding
        scope.launch(Dispatchers.IO) {
            try {
                val vector = TapNestAiHttp.embed(endpoint, m.text)
                store.setMemoryVector(petId, m.id, vector, m.text)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                withContext(Dispatchers.Main) { notify("记忆已保存，但向量生成失败；可以稍后重试") }
            } finally {
                withContext(Dispatchers.Main) { refresh() }
            }
        }
    }

    fun saveManualMemory(id: String?, text: String) {
        if (memoryBusy || text.isBlank()) return
        memoryBusy = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    if (id == null) store.addMemory(petId, text)
                    else store.editMemory(petId, id, text)
                }
                refresh()
                newMemory = ""
                editingMemory = null
                editingText = ""
                notify("记忆已保存到本机")
                indexMemory(saved) // Optional one-time embedding; no paid retry.
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify(e.message ?: "记忆保存失败") }
            finally { memoryBusy = false }
        }
    }

    val worldbookPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val data = context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    } ?: error("无法读取世界书文件")
                    TapNestWorldBookImport.parse(data)
                }
                if (parsed.isEmpty()) error("没有找到可用的世界书条目")
                val remaining = 40 - settings.worldBooks.size
                if (remaining <= 0) error("世界书最多挂载 40 条，请先整理已有条目")
                val accepted = parsed.take(remaining)
                settings = settings.copy(worldBooks = settings.worldBooks + accepted)
                notify("已导入 ${accepted.size} 条世界书条目")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify(e.message ?: "世界书导入失败") }
        }
    }

    NestSection("🐾 可选 AI 模式", "默认关闭。关闭后还是原来的点点栖：原本的触摸、台词、动作和页面不变，不调用任何聊天 / 记忆 API。")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("开启 API 聊天与记忆", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Switch(checked = settings.enabled, onCheckedChange = { settings = settings.copy(enabled = it) })
    }
    if (!settings.enabled) {
        Text("不使用 AI 的话，不需要填写 API、人设、世界书或记忆设置。以前填过的内容会保留在本机，重新开启时可以接着用。",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        return
    }
    HorizontalDivider()
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("💬 日常聊天", "🎭 人设", "📚 世界书", "🧠 记忆库", "⚙️ API 与互动").forEachIndexed { i, title ->
            FilterChip(selected = tab == i, onClick = {
                tab = i
                refresh()
            }, label = { Text(title) })
        }
    }

    when (tab) {
        0 -> {
            TapNestAiChatPanel(petId, settings)
        }
        1 -> {
            NestSection("🎭 人设与世界", "都可以留空；按各自的身份注入，不需要写复杂的角色卡。每只桌宠有自己的设置。")
            OutlinedTextField(
                value = settings.charProfile.ifBlank { settings.personality },
                onValueChange = { settings = settings.copy(charProfile = it.take(6000), personality = "") },
                label = { Text("Char 简单人设（是谁、性格、说话方式、关系）") },
                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 9
            )
            OutlinedTextField(
                value = settings.userDisplayName,
                onValueChange = { settings = settings.copy(userDisplayName = it.take(50)) },
                label = { Text("你的名字（用于角色对话、记忆提取和聊天标签）") },
                placeholder = { Text("例如：言略") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = settings.userProfile,
                onValueChange = { settings = settings.copy(userProfile = it.take(6000)) },
                label = { Text("你的人设（喜好、习惯、与角色的关系）") },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 8
            )
            OutlinedTextField(
                value = settings.worldSetting,
                onValueChange = { settings = settings.copy(worldSetting = it.take(8000)) },
                label = { Text("基础世界设定（所在世界、生活环境、背景）") },
                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 10
            )
            HorizontalDivider()
            NestSection("🕒 时间戳与时间感知", "两个独立开关，不会修改实际聊天或记忆的保存时间。")
            AiSwitch("将每条历史聊天的时间戳一起提供给 AI", settings.showHistoryTimestamps) {
                settings = settings.copy(showHistoryTimestamps = it)
            }
            AiSwitch("AI 感知手机当前日期、时间及时效", settings.timeAwareness) {
                settings = settings.copy(timeAwareness = it)
            }
            HorizontalDivider()
            NestSection("📝 内置提示词（可修改）", "默认告诉角色：现在是桌宠形态、聊天口语化、别把用户心理猜测当事实。你可以自由修改。")
            OutlinedTextField(
                value = settings.systemPrompt,
                onValueChange = { settings = settings.copy(systemPrompt = it.take(6000)) },
                label = { Text("桌宠专属系统提示词") },
                modifier = Modifier.fillMaxWidth(), minLines = 7, maxLines = 16
            )
            OutlinedButton(onClick = {
                settings = settings.copy(systemPrompt = DEFAULT_PET_SYSTEM_PROMPT)
            }) { Text("恢复默认口语化桌宠提示词") }
            Button(onClick = { saveNow() }, modifier = Modifier.fillMaxWidth()) {
                Text("💾 保存人设、世界与提示词")
            }
        }
        2 -> {
            NestSection("📚 世界书挂载", "本机保存、按角色分别挂载；常驻条目一直注入，关键词条目只匹配本轮聊天输入，不读用户人设或记忆。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (settings.worldBooks.size >= 40) return@Button
                    val added = AiWorldBookEntry(title = "新条目")
                    settings = settings.copy(worldBooks = settings.worldBooks + added)
                    selectedBook = added.id
                }, enabled = settings.worldBooks.size < 40) { Text("＋ 新增条目") }
                OutlinedButton(onClick = {
                    worldbookPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                }, enabled = settings.worldBooks.size < 40) { Text("导入世界书 JSON") }
            }
            Text("支持常见的世界书 JSON（如 entries / key / content / constant），导入后可逐条调整。最多挂载 40 条。",
                style = MaterialTheme.typography.bodySmall)
            if (settings.worldBooks.isEmpty()) {
                Text("还没有世界书。可以直接手写条目，或者从手机选择 JSON 文件。")
            }
            settings.worldBooks.forEach { book ->
                key(book.id) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(book.title.ifBlank { "未命名条目" }.take(30),
                                    modifier = Modifier.weight(1f),
                                    fontWeight = FontWeight.SemiBold)
                                Switch(checked = book.enabled, onCheckedChange = { yes ->
                                    settings = settings.copy(worldBooks = settings.worldBooks.map {
                                        if (it.id == book.id) it.copy(enabled = yes) else it
                                    })
                                })
                                TextButton(onClick = {
                                    selectedBook = if (selectedBook == book.id) null else book.id
                                }) { Text(if (selectedBook == book.id) "收起" else "编辑") }
                            }
                            Text(
                                (if (book.keywordOnly) "关键词触发：" + book.keywords else "常驻注入") +
                                    " · " + book.content.take(60),
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (selectedBook == book.id) {
                                fun change(next: AiWorldBookEntry) {
                                    settings = settings.copy(worldBooks = settings.worldBooks.map {
                                        if (it.id == book.id) next else it
                                    })
                                }
                                OutlinedTextField(book.title,
                                    onValueChange = { change(book.copy(title = it.take(80))) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("条目名称") })
                                AiSwitch("仅在关键词命中时挂载", book.keywordOnly) {
                                    change(book.copy(keywordOnly = it))
                                }
                                if (book.keywordOnly)
                                    OutlinedTextField(book.keywords,
                                        onValueChange = { change(book.copy(keywords = it.take(500))) },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("关键词（逗号分隔）") })
                                OutlinedTextField(book.content,
                                    onValueChange = { change(book.copy(content = it.take(6000))) },
                                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 10,
                                    label = { Text("世界书内容") })
                                TextButton(onClick = { deleteBook = book.id }) {
                                    Text("删除这条世界书", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            if (deleteBook != null)
                AlertDialog(
                    onDismissRequest = { deleteBook = null },
                    title = { Text("删除这条世界书？") },
                    text = { Text("只删除当前桌宠的这一条，不影响其他条目。") },
                    confirmButton = {
                        TextButton(onClick = {
                            settings = settings.copy(worldBooks = settings.worldBooks.filterNot { it.id == deleteBook })
                            selectedBook = null
                            deleteBook = null
                        }) { Text("确认删除") }
                    },
                    dismissButton = { TextButton(onClick = { deleteBook = null }) { Text("取消") } }
                )
            Button(onClick = { saveNow() }, modifier = Modifier.fillMaxWidth()) {
                Text("💾 保存世界书挂载与条目")
            }
        }
        3 -> {
            NestSection("🧠 记忆库", "可以亲手新增、修改、删除长期记忆。修改后旧向量会清空；如果设置了硅基流动，会在保存后重新生成语义向量。")
            Text("已有 ${state.memories.size} 条记忆；已向量化 ${state.memories.count { it.vector.isNotEmpty() }} 条。真实聊天 ${com.deskpet.data.TapNestConversationPolicy.modelContext(state.turns).size} 条；固定台词 ${state.turns.count { com.deskpet.data.TapNestConversationPolicy.isFixedSpeech(it) }} 条（仅显示）。",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = newMemory,
                onValueChange = { newMemory = it.take(3000) },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 8,
                label = { Text("手动写入一条长期记忆") }
            )
            Button(onClick = { saveManualMemory(null, newMemory) },
                enabled = !memoryBusy && newMemory.isNotBlank()) { Text("＋ 加入记忆库") }
            HorizontalDivider()
            NestSection("自动总结与召回", "每N条角色真实生成的消息触发一次自动记忆整理：同一轮连发3个气泡算3条。提前设定的固定台词、定时提醒不计数也不进入记忆提取；你发的消息和客观互动事件可作为总结内容，但不占角色消息条数。")
            AiNumber("每多少条角色真实消息总结一次（2～200）", settings.memory.summarizeEvery, 2..200) {
                settings = settings.copy(memory = settings.memory.copy(summarizeEvery = it))
            }
            AiNumber("保留多少条最近真实聊天（0～200）", settings.memory.keepRecent, 0..200) {
                settings = settings.copy(memory = settings.memory.copy(keepRecent = it))
            }
            AiNumber("每轮注入最近长期记忆（默认 5）", settings.memory.latestMemories, 0..20) {
                settings = settings.copy(memory = settings.memory.copy(latestMemories = it))
            }
            AiNumber("语义向量召回条数（默认 10）", settings.memory.vectorRecall, 0..30) {
                settings = settings.copy(memory = settings.memory.copy(vectorRecall = it))
            }
            Text("固定台词仅留在本地显示，不当作角色真实发言；旧版已经总结进长期记忆的台词不会自动删除，可手动检查。总结失败不会删除未整理的聊天。",
                style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            NestSection("📦 手动整理未总结记录", "不必等达到自动阈值。一次处理目前所有未总结原话；长对话会分批总结，保存成功一批才清理对应的旧消息。")
            Text("待整理真实聊天 ${com.deskpet.data.TapNestConversationPolicy.unsummarized(state).size} 条，其中角色真实消息 ${com.deskpet.data.TapNestConversationPolicy.countGeneratedMessages(com.deskpet.data.TapNestConversationPolicy.unsummarized(state))} 条；固定文案不计入。",
                style = MaterialTheme.typography.bodySmall)
            AiNumber("这次总结后保留最近 X 条原始消息（0～200）",
                manualKeepRecent, 0..200) {
                manualKeepRecent = it
            }
            Button(
                enabled = !manualSummarizing &&
                    com.deskpet.data.TapNestConversationPolicy.unsummarized(state).isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { manualConfirm = true }
            ) { Text(if (manualSummarizing) "正在整理…" else "🧠 手动总结当前全部未整理聊天") }
            if (manualProgress.isNotBlank())
                Text(manualProgress, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            if (manualConfirm) {
                val count = com.deskpet.data.TapNestConversationPolicy.unsummarized(state).size
                AlertDialog(
                    onDismissRequest = { manualConfirm = false },
                    title = { Text("整理未总结聊天？") },
                    text = { Text("目前有 ${count} 条未总结的真实消息，固定台词不纳入。会按需分批调用记忆总结 API，可能产生费用。每批成功才清理旧聊天；本次保留最近 ${manualKeepRecent} 条真实聊天。") },
                    confirmButton = {
                        TextButton(onClick = {
                            manualConfirm = false
                            manualSummarizing = true
                            manualProgress = "准备整理…"
                            val keep = manualKeepRecent
                            val snapshot = settings
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { store.saveSettings(petId, snapshot) }
                                    val result = withContext(Dispatchers.IO) {
                                        TapNestAiEngine(store).summarizeAllUnsummarized(petId, keep) { finished ->
                                            withContext(Dispatchers.Main) {
                                                manualProgress = "已经成功保存 ${finished} 批记忆…"
                                                refresh()
                                            }
                                        }
                                    }
                                    refresh()
                                    manualProgress = if (result.batches == 0) "没有待整理消息。"
                                    else "✅ 已整理完毕，成功保存 ${result.batches} 批长期记忆。本次保留最近 ${keep} 条真实原话。"
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) {
                                    refresh()
                                    manualProgress = "❌ 整理中断：" +
                                        (e.message ?: "接口失败") + "。已成功保存的批次保留，剩余原聊天不会丢失。"
                                } finally { manualSummarizing = false }
                            }
                        }) { Text("确认开始") }
                    },
                    dismissButton = {
                        TextButton(onClick = { manualConfirm = false }) { Text("取消") }
                    }
                )
            }
            HorizontalDivider()
            NestSection("已保存的长期记忆", "可编辑原文，也可单条删除。只有已经向量化的记忆才能参与语义匹配；未向量化的仍能进入最近记忆。")
            OutlinedButton(onClick = { refresh() }) { Text("刷新记忆列表") }
            if (state.memories.isEmpty()) Text("目前还没有长期记忆～")
            state.memories.takeLast(memLimit).asReversed().forEach { note ->
                key(note.id) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("记忆整理：" + clock.format(Date(note.atMillis)) + " · " +
                                    if (note.vector.isNotEmpty()) "✓ 已向量化" else "未向量化",
                                style = MaterialTheme.typography.labelSmall)
                            Text(
                                if (note.sourceStartMillis != null && note.sourceEndMillis != null)
                                    "原对话：" + clock.format(Date(note.sourceStartMillis)) + " 至 " +
                                        clock.format(Date(note.sourceEndMillis))
                                else "原对话时间：旧记忆未单独记录",
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (editingMemory == note.id) {
                                OutlinedTextField(
                                    value = editingText,
                                    onValueChange = { editingText = it.take(3000) },
                                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 8,
                                    label = { Text("编辑记忆正文") }
                                )
                                Row {
                                    Button(onClick = { saveManualMemory(note.id, editingText) },
                                        enabled = !memoryBusy && editingText.isNotBlank()) { Text("保存修改") }
                                    TextButton(onClick = { editingMemory = null }) { Text("取消") }
                                }
                            } else {
                                Text(note.text.take(3000))
                                Row {
                                    TextButton(onClick = {
                                        editingMemory = note.id
                                        editingText = note.text
                                    }) { Text("编辑") }
                                    TextButton(onClick = { indexMemory(note) },
                                        enabled = settings.embedding.configured()) { Text("生成 / 更新向量") }
                                    TextButton(onClick = { deleteMemory = note.id }) {
                                        Text("删除", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (state.memories.size > memLimit)
                OutlinedButton(onClick = { memLimit += 20 }) { Text("再显示 20 条记忆") }
            if (deleteMemory != null)
                AlertDialog(
                    onDismissRequest = { deleteMemory = null },
                    title = { Text("确定删除这条记忆？") },
                    text = { Text("这会从当前桌宠的本地记忆库中删除，无法撤销。") },
                    confirmButton = {
                        TextButton(onClick = {
                            val id = deleteMemory ?: return@TextButton
                            deleteMemory = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { store.deleteMemory(petId, id) }
                                    refresh()
                                    if (editingMemory == id) editingMemory = null
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { notify(e.message ?: "删除失败") }
                            }
                        }) { Text("删除") }
                    },
                    dismissButton = { TextButton(onClick = { deleteMemory = null }) { Text("取消") } }
                )
        }
        else -> {
            NestSection("⚙️ 独立聊天 API", "每只桌宠独立填写，支持 OpenAI 兼容 /v1。直接联系你填写的 API 提供商，不经过糯米机或点点栖自己的后端。")
            AiEndpointEditor("对话 API", settings.chat) {
                settings = settings.copy(chat = it)
            }
            TapNestAiEndpointTools("聊天 API", settings.chat, "chat") { model ->
                settings = settings.copy(chat = settings.chat.copy(model = model))
            }
            OutlinedButton(onClick = { importExpanded = !importExpanded }) {
                Text(if (importExpanded) "收起 JSON 导入" else "粘贴 JSON 导入聊天 API")
            }
            if (importExpanded) {
                OutlinedTextField(value = importJson,
                    onValueChange = { importJson = it.take(5000) },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 5,
                    label = { Text("包含 base_url / api_key / model 的 JSON") })
                Button(onClick = {
                    try {
                        val json = JSONObject(importJson)
                        fun get(vararg keys: String): String? = keys.firstNotNullOfOrNull {
                            json.optString(it).takeIf(String::isNotBlank)
                        }
                        settings = settings.copy(chat = settings.chat.copy(
                            baseUrl = get("base_url", "baseUrl", "api_url", "apiUrl", "url")
                                ?: settings.chat.baseUrl,
                            apiKey = get("api_key", "apiKey", "key", "token")
                                ?: settings.chat.apiKey,
                            model = get("model", "model_name", "modelName")
                                ?: settings.chat.model
                        ))
                        importJson = ""
                        importExpanded = false
                        notify("已填入聊天 API")
                    } catch (e: Exception) { notify("JSON 结构不正确") }
                }, enabled = importJson.isNotBlank()) { Text("导入配置") }
            }
            HorizontalDivider()
            NestSection("🐾 触摸与聊天", "连续戳动停止 3 秒后整段最多请求一次；只在 AI 模式开启时生效。")
            AiSwitch("点触可触发聊天", settings.tapChat) {
                settings = settings.copy(tapChat = it)
            }
            AiNumber("连续戳几下才请求（1～20）", settings.minTaps, 1..20) {
                settings = settings.copy(minTaps = it)
            }
            AiSwitch("双击弹出小输入框", settings.doubleTapInput) {
                settings = settings.copy(doubleTapInput = it)
            }
            AiSwitch("喂食 / 洗澡 / 玩耍时聊天", settings.interactionChat) {
                settings = settings.copy(interactionChat = it)
            }
            AiNumber("自动发言间隔（分钟，0=关闭）", settings.autoSpeakMinutes, 0..1440) {
                settings = settings.copy(autoSpeakMinutes = it)
            }
            HorizontalDivider()
            OutlinedButton(onClick = { summaryExpanded = !summaryExpanded }) {
                Text(if (summaryExpanded) "收起总结专用 API" else "展开记忆总结专用 API（可选）")
            }
            if (summaryExpanded) {
                AiEndpointEditor("专属记忆总结 API（留空使用聊天 API）", settings.summary) {
                    settings = settings.copy(summary = it)
                }
                TapNestAiEndpointTools("总结 API", settings.summary, "chat") { model ->
                    settings = settings.copy(summary = settings.summary.copy(model = model))
                }
            }
            NestSection("🔎 硅基流动向量", "默认 BAAI/bge-m3。只有设置 Key 才会生成向量；手动新增或编辑记忆也会更新向量。")
            AiEndpointEditor("硅基流动 /v1/embeddings", settings.embedding) {
                settings = settings.copy(embedding = it)
            }
            TapNestAiEndpointTools("向量 API", settings.embedding, "embedding") { model ->
                settings = settings.copy(embedding = settings.embedding.copy(model = model))
            }
            Button(onClick = { saveNow() }, modifier = Modifier.fillMaxWidth()) {
                Text("💾 保存 API 与互动设置")
            }
            Text("请自己填写自己的 API Key，不要把 Key 写进准备分享的安装包或人设世界书。对话和向量请求可能产生 API 提供商费用。",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun AiEndpointEditor(title: String, endpoint: AiEndpoint, onChange: (AiEndpoint) -> Unit) {
    Text(title, fontWeight = FontWeight.Medium)
    OutlinedTextField(endpoint.baseUrl,
        onValueChange = { onChange(endpoint.copy(baseUrl = it.take(600))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("API 地址（HTTPS /v1）") })
    OutlinedTextField(endpoint.apiKey,
        onValueChange = { onChange(endpoint.copy(apiKey = it.take(1000))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("API Key") },
        visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(endpoint.model,
        onValueChange = { onChange(endpoint.copy(model = it.take(150))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("模型名") })
}

@Composable
private fun AiSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AiNumber(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var draft by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = draft,
        onValueChange = { input ->
            draft = input.filter { it.isDigit() }.take(5)
            draft.toIntOrNull()?.let { onChange(it.coerceIn(range.first, range.last)) }
        },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
        ),
        label = { Text(label) }
    )
}
