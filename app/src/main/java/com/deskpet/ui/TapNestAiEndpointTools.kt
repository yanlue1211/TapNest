package com.deskpet.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deskpet.data.AiEndpoint
import com.deskpet.data.TapNestAiHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** API inspection/test is explicit: no hidden requests or changes to conversations. */
@Composable
internal fun TapNestAiEndpointTools(
    label: String,
    endpoint: AiEndpoint,
    kind: String,
    onSelectModel: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var models by remember(endpoint.baseUrl, endpoint.apiKey) { mutableStateOf<List<String>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            enabled = endpoint.baseUrl.isNotBlank() && endpoint.apiKey.isNotBlank() && !loading,
            onClick = {
                loading = true
                result = ""
                scope.launch {
                    try {
                        models = withContext(Dispatchers.IO) { TapNestAiHttp.models(endpoint) }
                        result = if (models.isEmpty()) "接口没有返回可选模型，可手动填写模型名"
                            else "成功获取 ${models.size} 个模型，点下方选择"
                        expanded = models.isNotEmpty()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        result = e.message ?: "拉取失败；仍可以自己填写模型名称"
                    } finally { loading = false }
                }
            }
        ) { Text(if (loading) "获取中…" else "拉取模型") }
        OutlinedButton(
            enabled = endpoint.configured() && !testing,
            onClick = {
                testing = true
                result = ""
                scope.launch {
                    try {
                        val output = withContext(Dispatchers.IO) {
                            if (kind == "embedding") {
                                val embedding = TapNestAiHttp.embed(endpoint, "点点栖向量连接测试")
                                "✅ 向量接口成功：${embedding.size} 维，模型 ${endpoint.model}"
                            } else {
                                val response = TapNestAiHttp.chat(
                                    endpoint,
                                    "这是一次用户主动发起的连通性测试，请只回复一句简短的中文问候。",
                                    listOf("user" to "你好，请回复一句话作为测试。")
                                )
                                "✅ ${label}测试成功：${response.take(100)}"
                            }
                        }
                        result = output
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        result = "❌ ${label}测试失败：" + (e.message ?: "接口未返回正确响应")
                    } finally { testing = false }
                }
            }
        ) { Text(if (testing) "测试中…" else if (kind == "embedding") "测试向量接口" else "测试 API") }
    }

    if (models.isNotEmpty()) {
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text("选择已拉取的模型（${models.size}） ▾")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                Column(Modifier.widthIn(min = 220.dp, max = 340.dp).heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(100) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        singleLine = true, placeholder = { Text("搜索模型名") }
                    )
                    val shown = models.filter {
                        query.isBlank() || it.contains(query, ignoreCase = true)
                    }.take(60)
                    if (shown.isEmpty()) {
                        Text("没有找到匹配模型", modifier = Modifier.padding(10.dp))
                    }
                    shown.forEach { model ->
                        DropdownMenuItem(
                            text = { Text(model, maxLines = 2) },
                            onClick = {
                                onSelectModel(model)
                                expanded = false
                                result = "已选中：$" + "{model}。点击保存后生效。"
                            }
                        )
                    }
                }
            }
        }
    }
    if (result.isNotBlank()) {
        Text(result.take(280), style = MaterialTheme.typography.bodySmall,
            color = if (result.startsWith("❌")) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary)
    }
    Text(
        if (kind == "embedding") "测试只提交一段短文字检查向量维度，不会创建或修改长期记忆。"
        else "拉取模型通常不消耗对话额度；测试会向所填服务商发送一次真实请求，可能产生少量费用。不会写入聊天或记忆。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
