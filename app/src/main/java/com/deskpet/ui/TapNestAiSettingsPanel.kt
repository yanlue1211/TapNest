package com.deskpet.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.deskpet.data.*
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ordinary APK's own AI configuration. It never reads or alters SullyOS/GPT settings.
 * Credentials stay in the per-pet private settings file and are not exported with a pet.
 */
@Composable
fun TapNestAiSettingsPanel(petId: String) {
    val context = LocalContext.current
    val store = remember { TapNestAiStore(context) }
    val scope = rememberCoroutineScope()
    var settings by remember(petId) { mutableStateOf(store.getSettings(petId)) }
    var importJson by remember(petId) { mutableStateOf("") }
    var importExpanded by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var stats by remember(petId) { mutableStateOf(store.getMemory(petId)) }

    fun save() {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { store.saveSettings(petId, settings) }
                settings = store.getSettings(petId)
                stats = store.getMemory(petId)
                Toast.makeText(context, "已保存当前角色的 API 和记忆设置", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_LONG).show()
            }
        }
    }
    NestSection("💬 独立 API 对话", "普通版专用。每只桌宠的设置、历史和记忆互不混用。默认关闭，不会自动扣费。")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("开启 AI 聊天", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Switch(settings.enabled, onCheckedChange = { settings = settings.copy(enabled = it) })
    }
    AiEndpointEditor("对话 API（OpenAI 兼容 /v1）", settings.chat) {
        settings = settings.copy(chat = it)
    }
    OutlinedButton(onClick = { importExpanded = !importExpanded }) {
        Text(if (importExpanded) "收起 API JSON 导入" else "从 JSON 粘贴导入 API 配置")
    }
    if (importExpanded) {
        OutlinedTextField(value = importJson, onValueChange = { importJson = it.take(5000) },
            label = { Text("粘贴包含 base_url、api_key、model 的 JSON") },
            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 5)
        Button(onClick = {
            runCatching {
                val root = JSONObject(importJson)
                fun find(vararg names: String) = names.firstNotNullOfOrNull { key ->
                    root.optString(key).takeIf { it.isNotBlank() }
                }
                val endpoint = settings.chat.copy(
                    baseUrl = find("base_url", "baseUrl", "api_url", "apiUrl", "url") ?: settings.chat.baseUrl,
                    apiKey = find("api_key", "apiKey", "key", "token") ?: settings.chat.apiKey,
                    model = find("model", "model_name", "modelName") ?: settings.chat.model
                )
                settings = settings.copy(chat = endpoint)
                importJson = ""
                importExpanded = false
                Toast.makeText(context, "已填入表单，请点击下方保存", Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(context, "JSON 格式无效", Toast.LENGTH_SHORT).show() }
        }, enabled = importJson.isNotBlank()) { Text("导入到上面的对话 API") }
    }
    HorizontalDivider()
    NestSection("🐾 触摸与聊天", "参考糯米机桌宠：连续戳动停手满 3 秒后，每段最多请求一次。")
    AiSwitch("戳动可触发 AI 回复", settings.tapChat) {
        settings = settings.copy(tapChat = it)
    }
    AiNumber("每段至少戳几下才请求（1～20）", settings.minTaps, 1..20) {
        settings = settings.copy(minTaps = it)
    }
    AiSwitch("双击打开小输入框（不是大聊天页）", settings.doubleTapInput) {
        settings = settings.copy(doubleTapInput = it)
    }
    AiSwitch("喂食 / 洗澡 / 玩耍也能聊天", settings.interactionChat) {
        settings = settings.copy(interactionChat = it)
    }
    AiNumber("自动发言间隔（分钟；0=关闭）", settings.autoSpeakMinutes, 0..1440) {
        settings = settings.copy(autoSpeakMinutes = it)
    }
    OutlinedTextField(
        value = settings.personality,
        onValueChange = { settings = settings.copy(personality = it.take(6000)) },
        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
        label = { Text("角色设定 / 口吻（可选）") }
    )
    Text("关闭 API 时只显示原本的固定台词；即使开启 API，未满足戳动次数也不调用模型。",
        style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    NestSection("🧠 简易本地记忆", "总结成功后才清理旧聊天；最近消息保留原文，不会因为总结失败丢失。")
    AiNumber("累计多少条聊天消息整理一次（2～200）", settings.memory.summarizeEvery, 2..200) {
        settings = settings.copy(memory = settings.memory.copy(summarizeEvery = it))
    }
    AiNumber("保留最近多少条原始聊天（0～200）", settings.memory.keepRecent, 0..200) {
        settings = settings.copy(memory = settings.memory.copy(keepRecent = it))
    }
    AiNumber("每轮注入最近记忆（默认 5 条）", settings.memory.latestMemories, 0..20) {
        settings = settings.copy(memory = settings.memory.copy(latestMemories = it))
    }
    AiNumber("语义向量召回（默认 10 条）", settings.memory.vectorRecall, 0..30) {
        settings = settings.copy(memory = settings.memory.copy(vectorRecall = it))
    }
    Text("已记录：${stats.turns.size} 条原始聊天、${stats.memories.size} 条长期记忆（已向量化 ${stats.memories.count { it.vector.isNotEmpty() }} 条）。",
        style = MaterialTheme.typography.bodySmall)
    Text("小提醒：每累计设定数量的新聊天消息就会整理一次；保留原话的条数不影响总结频率。硅基流动未填 Key 时只注入最近记忆。",
        style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    OutlinedButton(onClick = { showSummary = !showSummary }) {
        Text(if (showSummary) "收起总结 API" else "展开专属记忆总结 API（可选）")
    }
    if (showSummary) {
        AiEndpointEditor("记忆总结专用 API（留空则使用对话 API）", settings.summary) {
            settings = settings.copy(summary = it)
        }
    }
    NestSection("🔎 硅基流动向量接口", "默认 BAAI/bge-m3。只负责记忆向量化与检索，不能替代对话 API。")
    AiEndpointEditor("SiliconFlow /v1/embeddings", settings.embedding) {
        settings = settings.copy(embedding = it)
    }
    Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("保存 API 与记忆设置") }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun AiEndpointEditor(title: String, endpoint: AiEndpoint, onChange: (AiEndpoint) -> Unit) {
    Text(title, fontWeight = FontWeight.Medium)
    OutlinedTextField(endpoint.baseUrl,
        onValueChange = { onChange(endpoint.copy(baseUrl = it.take(600))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("API 地址（HTTPS）") })
    OutlinedTextField(endpoint.apiKey,
        onValueChange = { onChange(endpoint.copy(apiKey = it.take(1000))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("API Key") },
        visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(endpoint.model,
        onValueChange = { onChange(endpoint.copy(model = it.take(150))) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("模型名") })
}

@Composable
private fun AiSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun AiNumber(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var draft by remember { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = draft,
        onValueChange = { incoming ->
            draft = incoming.filter { it.isDigit() }.take(5)
            draft.toIntOrNull()?.let { onChange(it.coerceIn(range.first, range.last)) }
        },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
        ),
        label = { Text(label) }
    )
}
