package com.deskpet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.deskpet.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Inspired by the GPT edition's clean chat surface, not coupled to its account API,
 * credentials, database, or app package. The ordinary API mode owns its own history.
 */
@Composable
internal fun TapNestAiChatPanel(petId: String, settings: TapNestAiSettings) {
    val context = LocalContext.current
    val store = remember(context) { TapNestAiStore(context) }
    val petRepository = remember(context) {
        (context.applicationContext as com.deskpet.DeskPetApp).petRepository
    }
    val pets by remember(petRepository) { petRepository.getAllPets() }
        .collectAsState(initial = emptyList())
    // displayName is the user's actual name for this pet, never its internal ID.
    // Observe changes live so later renames are also reflected in the chat.
    val charName = pets.firstOrNull { it.id == petId }?.displayName
        ?.trim()?.takeIf { it.isNotEmpty() } ?: "角色"
    val userName = settings.userDisplayName.trim().ifBlank { "你" }
    val scope = rememberCoroutineScope()
    var state by remember(petId) { mutableStateOf(store.getMemory(petId)) }
    var draft by remember(petId) { mutableStateOf("") }
    var error by remember(petId) { mutableStateOf("") }
    var busy by remember(petId) { mutableStateOf(false) }
    var visibleCount by remember(petId) { mutableIntStateOf(32) }
    val listState = rememberLazyListState()
    val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dayFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val visible = state.turns.takeLast(visibleCount)
    val newest = visible.lastOrNull()?.sequence

    LaunchedEffect(petId) {
        try {
            state = withContext(Dispatchers.IO) { store.getMemory(petId) }
        } catch (_: Exception) { /* Existing local data remains. */ }
        while (true) {
            delay(1800)
            try { state = withContext(Dispatchers.IO) { store.getMemory(petId) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Do not hide a visible chat on transient storage errors. */ }
        }
    }

    // Start at the newest message, then follow only when the user was already
    // near the bottom. Do not yank them away while they read older conversations.
    var didScrollInitially by remember(petId) { mutableStateOf(false) }
    LaunchedEffect(petId, newest, visible.size) {
        if (visible.isEmpty()) return@LaunchedEffect
        if (!didScrollInitially) {
            listState.scrollToItem(visible.lastIndex)
            didScrollInitially = true
        } else {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val bottom = listState.layoutInfo.totalItemsCount - 1
            if (lastVisible >= bottom - 2 && bottom >= 0) {
                listState.animateScrollToItem(visible.lastIndex)
            }
        }
    }

    NestSection("💬 日常聊天", "和角色真实产生的 AI 回复参与上下文与记忆整理；固定台词仅作为本地显示记录，不代表角色即时回复。")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFFF7FBF8),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD6EBDD))
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🐾 和${charName}的聊天", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), color = Color(0xFF365F47))
                Text("${state.turns.size} 条", style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF658A73))
            }
            if (state.turns.size > visibleCount) {
                TextButton(onClick = { visibleCount = (visibleCount + 32).coerceAtMost(1000) }) {
                    Text("↑ 查看更早的聊天")
                }
            }
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("🐶", style = MaterialTheme.typography.headlineLarge)
                        Text("还没说过话呢～", color = Color(0xFF5F8170))
                        Text("给它发一句，或者戳戳桌面的小家伙！",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF7B9487))
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(visible, key = { _, turn -> turn.sequence }) { index, turn ->
                        val today = dayFormat.format(Date(turn.atMillis))
                        val previous = visible.getOrNull(index - 1)?.let {
                            dayFormat.format(Date(it.atMillis))
                        }
                        if (today != previous) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Surface(color = Color(0xFFEAF4ED),
                                    shape = RoundedCornerShape(14.dp)) {
                                    Text(today,
                                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        color = Color(0xFF648572),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        TapNestChatBubble(turn, clock, settings.showHistoryTimestamps, charName, userName)
                    }
                }
            }
            if (busy) {
                Text("🐾 正在想怎么回复你…", modifier = Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF4D8060))
            }
            if (error.isNotBlank()) {
                Text(error, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            HorizontalDivider(color = Color(0xFFDCECE0))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(3000); error = "" },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(17.dp),
                    minLines = 1, maxLines = 4,
                    placeholder = { Text("跟${charName}说点什么…") },
                    enabled = !busy
                )
                Button(
                    onClick = {
                        val input = draft.trim()
                        if (input.isEmpty() || busy) return@Button
                        val snapshot = settings
                        draft = ""
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    store.saveSettings(petId, snapshot)
                                    TapNestAiEngine(store).reply(petId, input)
                                }
                                state = withContext(Dispatchers.IO) { store.getMemory(petId) }
                                if (result.warning.isNotBlank()) error = result.warning
                                // Reply is shown immediately; summarization never blocks this UI.
                                scope.launch(Dispatchers.IO) {
                                    try { TapNestAiEngine(store).summarizeIfNeeded(petId) }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { /* Original chat remains intact. */ }
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                state = withContext(Dispatchers.IO) { store.getMemory(petId) }
                                error = e.message ?: "发送失败，输入内容已保存为本地聊天"
                            } finally { busy = false }
                        }
                    },
                    enabled = draft.isNotBlank() && !busy && settings.chat.configured(),
                    modifier = Modifier.heightIn(min = 56.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 15.dp)
                ) { Text("发送") }
            }
        }
    }
    if (!settings.chat.configured()) {
        Text("要先去「API 与互动」填写聊天接口，才可以发送消息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
    }
    Text("较早的原始聊天在总结成功后可能被清理；重要内容可以在记忆库里查看。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TapNestChatBubble(
    turn: TapNestChatTurn,
    clock: SimpleDateFormat,
    showTime: Boolean,
    charName: String,
    userName: String
) {
    val event = turn.origin == "event" || turn.origin == "reminder"
    val self = turn.role == "user" && !event
    val fixed = turn.origin == "bubble"
    val text = if (turn.origin == "event") when {
        turn.content.startsWith("现在可以自然地和用户主动") -> "桌宠主动找你聊天"
        turn.content.contains("连续戳了你") ->
            Regex("连续戳了你\\s*(\\d+)").find(turn.content)?.groupValues?.getOrNull(1)
                ?.let { "你连续戳了桌宠 ${it} 下" } ?: "你戳了戳桌宠"
        turn.content.contains("FEED") -> "你和桌宠进行了喂食互动"
        turn.content.contains("BATH") -> "你和桌宠进行了洗澡互动"
        turn.content.contains("PLAY") -> "你和桌宠进行了玩耍互动"
        else -> "和桌宠的一次互动"
    } else turn.content

    if (fixed) {
        // This is a user-configured on-device line, NOT a model response.
        // Give it its own neutral card rather than an assistant speech bubble.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(color = Color(0xFFF0F1F1),
                shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("📌 固定台词 · 不参与 AI 记忆" +
                        if (showTime) " · " + clock.format(Date(turn.atMillis)) else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF64756C))
                    Text(turn.content.take(8000),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF52635A))
                }
            }
        }
        return
    }

    if (event) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(color = Color(0xFFE8F1EC), shape = RoundedCornerShape(16.dp)) {
                Text((if (turn.origin == "reminder") "⏰ " else "🐾 ") + text.take(160),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    color = Color(0xFF6A8776),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement =
        if (self) Arrangement.End else Arrangement.Start) {
        Column(
            modifier = Modifier.fillMaxWidth(0.87f),
            horizontalAlignment = if (self) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!self) Text("🐾 ${charName} · 实时回复",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF527A61))
                if (showTime) Text(clock.format(Date(turn.atMillis)),
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF8AA294))
                if (self) Text(userName, style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF527A61))
            }
            Surface(
                shape = RoundedCornerShape(
                    topStart = 18.dp, topEnd = 18.dp,
                    bottomStart = if (self) 18.dp else 5.dp,
                    bottomEnd = if (self) 5.dp else 18.dp
                ),
                color = if (self) Color(0xFFDFF3E5) else Color.White,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, if (self) Color(0xFFC8E8D1) else Color(0xFFE3ECE6))
            ) {
                Text(text.take(8000),
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF324D3E))
            }
        }
    }
}
