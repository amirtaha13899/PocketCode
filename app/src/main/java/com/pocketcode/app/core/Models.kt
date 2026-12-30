package com.pocketcode.app.core

import org.json.JSONArray
import org.json.JSONObject

enum class ProviderMode { ANTHROPIC, OPENAI }

enum class AppLanguage(val code: String) { EN("en"), FA("fa") }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class ApiConfig(
    val baseUrl: String = DEFAULT_ANTHROPIC_URL,
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val mode: ProviderMode = ProviderMode.ANTHROPIC,
) {
    val isComplete: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    companion object {
        const val DEFAULT_ANTHROPIC_URL = "https://api.anthropic.com"
        const val DEFAULT_OPENAI_URL = "https://api.groq.com/openai/v1"
        const val DEFAULT_MODEL = "claude-sonnet-4-5"
        const val GROQ_URL = "https://api.groq.com/openai/v1"

        fun presetsFor(mode: ProviderMode): List<Preset> = when (mode) {
            ProviderMode.ANTHROPIC -> listOf(
                Preset("Claude Sonnet 4.5", "claude-sonnet-4-5", DEFAULT_ANTHROPIC_URL),
                Preset("Claude Opus 4.1", "claude-opus-4-1", DEFAULT_ANTHROPIC_URL),
                Preset("Claude Haiku 4.5", "claude-haiku-4-5", DEFAULT_ANTHROPIC_URL),
            )
            ProviderMode.OPENAI -> listOf(
                Preset("Groq - Llama 3.3 70B", "llama-3.3-70b-versatile", GROQ_URL),
                Preset("Groq - GPT-OSS 120B", "openai/gpt-oss-120b", GROQ_URL),
                Preset("Groq - Qwen3 32B", "qwen/qwen3-32b", GROQ_URL),
            )
        }

        /** Base URL in the form the Anthropic client expects (no trailing slash, no /v1). */
        fun normalizeAnthropicBase(url: String): String {
            var u = url.trim().trimEnd('/')
            if (u.endsWith("/v1/messages")) u = u.removeSuffix("/v1/messages")
            if (u.endsWith("/v1")) u = u.removeSuffix("/v1")
            return u.trimEnd('/')
        }

        /** Base URL for an OpenAI-compatible chat completions endpoint. */
        fun normalizeOpenAiBase(url: String): String {
            var u = url.trim().trimEnd('/')
            if (u.endsWith("/chat/completions")) u = u.removeSuffix("/chat/completions")
            return u.trimEnd('/')
        }
    }
}

data class Preset(val label: String, val model: String, val baseUrl: String)

// ---------- Chat ----------

sealed interface Block {
    data class Text(val text: String) : Block
    data class ToolUse(
        val id: String,
        val name: String,
        val inputJson: String,
        val result: String? = null,
        val isError: Boolean = false,
        val running: Boolean = true,
    ) : Block
}

data class ChatMessage(
    val id: String,
    val role: String, // "user" | "assistant"
    val blocks: List<Block>,
    val ts: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
)

data class Usage(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cacheReadTokens: Long = 0,
    val cacheWriteTokens: Long = 0,
    val costUsd: Double = 0.0,
    val turns: Int = 0,
) {
    val totalTokens: Long get() = inputTokens + outputTokens
}

data class ChatSession(
    val id: String,
    val title: String,
    val claudeSessionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    val usage: Usage = Usage(),
)

// ---------- Runtime ----------

enum class Stage {
    IDLE, CHECKING, ROOTFS_DOWNLOAD, ROOTFS_VERIFY, ROOTFS_EXTRACT, BOOTSTRAP, CLAUDE_INSTALL, CLI_VERIFY, READY, ERROR
}

enum class ErrorKind {
    UNSUPPORTED_DEVICE, STORAGE, NETWORK, CHECKSUM, EXTRACTION, BOOTSTRAP, CLAUDE_INSTALL, CLAUDE_NOT_FOUND, API_CONFIG, PROCESS, UNKNOWN
}

enum class FixAction { RETRY, REDOWNLOAD, REINSTALL_CLAUDE, OPEN_SETTINGS }

data class AppError(
    val kind: ErrorKind,
    val detail: String,
    val fix: FixAction? = FixAction.RETRY,
)

data class RuntimeStatus(
    val stage: Stage = Stage.IDLE,
    val progress: Float = 0f,
    val detail: String? = null,
    val claudeVersion: String? = null,
    val error: AppError? = null,
)

// ---------- Permission prompts ----------

data class PermissionRequestData(
    val requestId: String,
    val toolName: String,
    val description: String?,
    val inputJson: String,
    val suggestionsJson: String?,
)

enum class TestHint { NONE, INCOMPLETE, OK, AUTH, MODEL, RATE, SERVER, NETWORK, BAD_RESPONSE }

data class TestResult(val ok: Boolean, val hint: TestHint, val detail: String? = null)

// ---------- Persistence helpers ----------

fun ChatSession.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id)
    o.put("title", title)
    o.put("claudeSessionId", claudeSessionId ?: JSONObject.NULL)
    o.put("createdAt", createdAt)
    o.put("updatedAt", updatedAt)
    o.put("usage", JSONObject().apply {
        put("inputTokens", usage.inputTokens)
        put("outputTokens", usage.outputTokens)
        put("cacheReadTokens", usage.cacheReadTokens)
        put("cacheWriteTokens", usage.cacheWriteTokens)
        put("costUsd", usage.costUsd)
        put("turns", usage.turns)
    })
    val arr = JSONArray()
    for (m in messages) {
        arr.put(JSONObject().apply {
            put("id", m.id)
            put("role", m.role)
            put("ts", m.ts)
            put("isError", m.isError)
            put("blocks", JSONArray().apply {
                for (b in m.blocks) {
                    when (b) {
                        is Block.Text -> put(JSONObject().put("type", "text").put("text", b.text))
                        is Block.ToolUse -> put(JSONObject().apply {
                            put("type", "tool_use")
                            put("id", b.id)
                            put("name", b.name)
                            put("input", b.inputJson)
                            put("result", b.result ?: JSONObject.NULL)
                            put("isError", b.isError)
                            put("running", b.running)
                        })
                    }
                }
            })
        })
    }
    o.put("messages", arr)
    return o
}

fun JSONObject.toChatSession(): ChatSession {
    val u = optJSONObject("usage") ?: JSONObject()
    val msgs = mutableListOf<ChatMessage>()
    val mArr = optJSONArray("messages") ?: JSONArray()
    for (i in 0 until mArr.length()) {
        val m = mArr.getJSONObject(i)
        val blocks = mutableListOf<Block>()
        val bArr = m.optJSONArray("blocks") ?: JSONArray()
        for (j in 0 until bArr.length()) {
            val b = bArr.getJSONObject(j)
            when (b.optString("type")) {
                "text" -> blocks.add(Block.Text(b.optString("text")))
                "tool_use" -> blocks.add(
                    Block.ToolUse(
                        id = b.optString("id"),
                        name = b.optString("name"),
                        inputJson = b.optString("input"),
                        result = if (b.isNull("result")) null else b.optString("result"),
                        isError = b.optBoolean("isError"),
                        running = b.optBoolean("running"),
                    )
                )
            }
        }
        msgs.add(
            ChatMessage(
                id = m.optString("id"),
                role = m.optString("role"),
                blocks = blocks,
                ts = m.optLong("ts"),
                isError = m.optBoolean("isError"),
            )
        )
    }
    return ChatSession(
        id = optString("id"),
        title = optString("title"),
        claudeSessionId = if (isNull("claudeSessionId")) null else optString("claudeSessionId"),
        createdAt = optLong("createdAt"),
        updatedAt = optLong("updatedAt"),
        messages = msgs,
        usage = Usage(
            inputTokens = u.optLong("inputTokens"),
            outputTokens = u.optLong("outputTokens"),
            cacheReadTokens = u.optLong("cacheReadTokens"),
            cacheWriteTokens = u.optLong("cacheWriteTokens"),
            costUsd = u.optDouble("costUsd", 0.0),
            turns = u.optInt("turns"),
        ),
    )
}
