package com.pocketcode.app.api

import com.pocketcode.app.core.ApiConfig
import com.pocketcode.app.core.ProviderMode
import com.pocketcode.app.core.TestHint
import com.pocketcode.app.core.TestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Sends one tiny request to the configured endpoint and explains the result in plain words. */
class ConnectionTester(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()
) {
    suspend fun test(config: ApiConfig): TestResult = withContext(Dispatchers.IO) {
        if (config.baseUrl.isBlank() || config.apiKey.isBlank() || config.model.isBlank()) {
            return@withContext TestResult(false, TestHint.INCOMPLETE, null)
        }
        if (!config.baseUrl.startsWith("http://") && !config.baseUrl.startsWith("https://")) {
            return@withContext TestResult(false, TestHint.INCOMPLETE, "Base URL must start with http:// or https://")
        }
        when (config.mode) {
            ProviderMode.ANTHROPIC -> testAnthropic(config)
            ProviderMode.OPENAI -> testOpenAi(config)
        }
    }

    private fun testAnthropic(config: ApiConfig): TestResult {
        val url = ApiConfig.normalizeAnthropicBase(config.baseUrl) + "/v1/messages"
        val body = JSONObject()
            .put("model", config.model)
            .put("max_tokens", 8)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
        val req = Request.Builder()
            .url(url)
            .header("x-api-key", config.apiKey)
            .header("authorization", "Bearer ${config.apiKey}")
            .header("anthropic-version", "2023-06-01")
            .header("content-type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()
        return runRequest(req)
    }

    private fun testOpenAi(config: ApiConfig): TestResult {
        val base = ApiConfig.normalizeOpenAiBase(config.baseUrl)
        // 1. Check the key and list models when the endpoint supports it.
        val modelsReq = Request.Builder()
            .url("$base/models")
            .header("authorization", "Bearer ${config.apiKey}")
            .get()
            .build()
        try {
            client.newCall(modelsReq).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return TestResult(false, TestHint.AUTH, "HTTP ${resp.code}: ${short(resp.body?.string())}")
                }
                if (resp.isSuccessful) {
                    val text = resp.body?.string().orEmpty()
                    val ids = runCatching {
                        val data = JSONObject(text).optJSONArray("data") ?: JSONArray()
                        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id") }
                    }.getOrDefault(emptyList())
                    if (ids.isNotEmpty() && ids.none { it == config.model }) {
                        val sample = ids.take(6).joinToString(", ")
                        return TestResult(false, TestHint.MODEL, "Model '${config.model}' is not in the list from $base/models. Available: $sample")
                    }
                }
            }
        } catch (_: IOException) {
            // Fall through to the chat completion check, which reports the network error.
        }

        // 2. Make the smallest possible chat completion that uses the model.
        val body = JSONObject()
            .put("model", config.model)
            .put("max_tokens", 8)
            .put("stream", false)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
        val req = Request.Builder()
            .url("$base/chat/completions")
            .header("authorization", "Bearer ${config.apiKey}")
            .header("content-type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()
        return runRequest(req)
    }

    private fun runRequest(req: Request): TestResult {
        return try {
            client.newCall(req).execute().use { resp ->
                val text = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                if (resp.isSuccessful) {
                    TestResult(true, TestHint.OK, null)
                } else {
                    val detail = "HTTP ${resp.code}: ${short(text)}"
                    val hint = when {
                        resp.code == 401 || resp.code == 403 -> TestHint.AUTH
                        resp.code == 404 || resp.code == 400 -> {
                            val lower = text.lowercase()
                            if (lower.contains("model") || resp.code == 404) TestHint.MODEL else TestHint.BAD_RESPONSE
                        }
                        resp.code == 429 -> TestHint.RATE
                        resp.code in 500..599 -> TestHint.SERVER
                        else -> TestHint.BAD_RESPONSE
                    }
                    TestResult(false, hint, detail)
                }
            }
        } catch (e: IOException) {
            val msg = e.message ?: e.javaClass.simpleName
            TestResult(false, TestHint.NETWORK, msg)
        } catch (e: Throwable) {
            TestResult(false, TestHint.BAD_RESPONSE, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun short(text: String?): String = (text ?: "").replace(Regex("\\s+"), " ").take(280)

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
