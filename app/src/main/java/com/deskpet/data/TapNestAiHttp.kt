package com.deskpet.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal OpenAI-compatible client. HTTP calls are explicit user-enabled operations;
 * there is no cloud Worker, background polling, API logging, or paid retry/fallback.
 */
internal object TapNestAiHttp {
    private fun endpoint(base: String, suffix: String): URL {
        val clean = base.trim().trimEnd('/')
        require(clean.startsWith("https://", ignoreCase = true)) { "API 地址必须使用 HTTPS" }
        val root = clean.removeSuffix("/chat/completions").removeSuffix("/embeddings").removeSuffix("/models")
        val full = if (clean.endsWith(suffix)) clean else root + suffix
        val url = URL(full)
        require(url.protocol.equals("https", ignoreCase = true)) { "API 地址无效" }
        return url
    }

    private suspend fun request(config: AiEndpoint, suffix: String, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            require(config.configured()) { "请先填写完整的 API 地址、Key 和模型名" }
            val conn = endpoint(config.baseUrl, suffix).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 12_000
                conn.readTimeout = 55_000
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                val data = body.toString().toByteArray(Charsets.UTF_8)
                require(data.size <= 320_000) { "请求内容过大，请缩短上下文" }
                conn.outputStream.use { it.write(data) }
                val status = conn.responseCode
                if (status !in 200..299) error("API 返回 HTTP $status，请检查模型、接口或额度")
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                require(text.length < 1_500_000) { "API 响应过大" }
                JSONObject(text)
            } finally {
                conn.disconnect()
            }
        }

    /** Fetch a provider's model list without sending a chat message or creating a memory. */
    suspend fun models(config: AiEndpoint): List<String> = withContext(Dispatchers.IO) {
        require(config.baseUrl.isNotBlank() && config.apiKey.isNotBlank()) {
            "请填写 API 地址和 Key，再拉取模型列表"
        }
        val conn = endpoint(config.baseUrl, "/models").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 12_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) error("拉取模型失败：HTTP $code，服务商可能未开放 /models")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            require(text.length < 2_000_000) { "模型列表过大" }
            val root = JSONObject(text)
            val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
                ?: error("接口未返回标准模型列表；仍可手动填写模型名")
            (0 until minOf(arr.length(), 500)).mapNotNull { index ->
                val value = arr.opt(index)
                val name = when (value) {
                    is JSONObject -> value.optString("id").ifBlank { value.optString("name") }
                    is String -> value
                    else -> ""
                }.trim()
                name.takeIf { it.isNotBlank() && it.length <= 150 }
            }.distinct()
        } finally { conn.disconnect() }
    }

    suspend fun chat(config: AiEndpoint, system: String, turns: List<Pair<String, String>>): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", system))
        turns.forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val req = JSONObject().put("model", config.model.trim())
            .put("messages", messages).put("stream", false)
        val response = request(config, "/chat/completions", req)
        val choice = response.optJSONArray("choices")?.optJSONObject(0)
            ?: error("API 没有返回有效回复")
        val message = choice.optJSONObject("message")
        val raw = message?.opt("content")
        val text = when (raw) {
            is String -> raw
            is JSONArray -> buildString {
                for (i in 0 until raw.length()) {
                    val part = raw.optJSONObject(i) ?: continue
                    if (part.optString("type") == "text") append(part.optString("text"))
                }
            }
            else -> choice.optString("text")
        }
        return text.trim().take(12000).takeIf { it.isNotEmpty() }
            ?: error("模型返回空内容，请检查模型是否只输出思考")
    }

    suspend fun embed(config: AiEndpoint, input: String): List<Float> {
        val req = JSONObject().put("model", config.model.trim())
            .put("input", input.take(8000))
        val root = request(config, "/embeddings", req)
        val arr = root.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("embedding")
            ?: error("向量接口没有返回 embedding")
        require(arr.length() in 1..8192) { "向量维度无效" }
        return List(arr.length()) { arr.getDouble(it).toFloat() }
            .also { require(it.all { n -> n.isFinite() }) { "向量包含非法数字" } }
    }
}
