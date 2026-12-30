package com.pocketcode.app.bridge

import com.pocketcode.app.runtime.ProotRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicInteger

data class ToolUseData(val id: String, val name: String, val inputJson: String)

sealed interface BridgeEvent {
    data class Init(val sessionId: String?, val model: String?) : BridgeEvent
    data class TextDelta(val text: String) : BridgeEvent
    data class AssistantBlocks(val text: String?, val toolUses: List<ToolUseData>) : BridgeEvent
    data class ToolResult(val toolUseId: String, val content: String, val isError: Boolean) : BridgeEvent
    data class TurnResult(
        val isError: Boolean,
        val resultText: String?,
        val sessionId: String?,
        val costUsd: Double,
        val inputTokens: Long,
        val outputTokens: Long,
        val cacheReadTokens: Long,
        val cacheWriteTokens: Long,
        val numTurns: Int,
        val durationMs: Long,
    ) : BridgeEvent
    data class PermissionRequest(
        val requestId: String,
        val toolName: String,
        val inputJson: String,
        val description: String?,
        val suggestionsJson: String?,
    ) : BridgeEvent
    data class Exited(val code: Int, val stderrTail: String) : BridgeEvent
}

/**
 * Drives `claude -p` headlessly with stream-json on stdin and stdout.
 * No terminal output is ever parsed for user-visible content.
 */
class ClaudeBridge(
    private val runtime: ProotRuntime,
    private val extraEnv: Map<String, String>,
    private val resumeSessionId: String?,
    private val listener: Listener,
) {
    interface Listener {
        fun onEvent(event: BridgeEvent)
        fun onStderr(line: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()
    private val requestCounter = AtomicInteger(0)
    private val stderrTail = ArrayDeque<String>()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    var isAlive: Boolean = false
        private set

    @Volatile
    private var closed = false

    fun start() {
        val args = mutableListOf(
            "-p",
            "--output-format", "stream-json",
            "--verbose",
            "--input-format", "stream-json",
            "--include-partial-messages",
            "--permission-mode", "default",
            "--permission-prompt-tool", "stdio",
        )
        if (!resumeSessionId.isNullOrBlank()) {
            args += "--resume"
            args += resumeSessionId
        }
        val quoted = args.joinToString(" ") { "'" + it.replace("'", "'\\''") + "'" }
        val script = "cd /root/workspace && exec /root/.local/bin/claude $quoted"
        val cmd = runtime.prootCommand(listOf("/bin/bash", "-c", script))
        val pb = ProcessBuilder(cmd)
        pb.directory(runtime.filesDir)
        pb.environment().clear()
        pb.environment().putAll(runtime.baseEnv() + extraEnv)
        val p = pb.start()
        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream, Charsets.UTF_8))
        isAlive = true

        scope.launch { readStdout(p) }
        scope.launch { readStderr(p) }
        scope.launch {
            val code = try {
                p.waitFor()
            } catch (_: InterruptedException) {
                -1
            }
            isAlive = false
            if (!closed) {
                val tail = synchronized(stderrTail) { stderrTail.joinToString("\n").takeLast(900) }
                listener.onEvent(BridgeEvent.Exited(code, tail))
            }
        }
    }

    fun sendUserMessage(text: String): Boolean {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        val message = JSONObject().put("role", "user").put("content", content)
        return send(JSONObject().put("type", "user").put("message", message))
    }

    fun respondPermission(requestId: String, allow: Boolean, always: Boolean, inputJson: String, suggestionsJson: String?, message: String?) {
        val inner = JSONObject()
        if (allow) {
            inner.put("behavior", "allow")
            inner.put("updatedInput", runCatching { JSONObject(inputJson) }.getOrDefault(JSONObject()))
            if (always && !suggestionsJson.isNullOrBlank()) {
                runCatching { inner.put("updatedPermissions", JSONArray(suggestionsJson)) }
            }
        } else {
            inner.put("behavior", "deny")
            inner.put("message", message ?: "The user denied this tool use.")
        }
        val response = JSONObject()
            .put("subtype", "success")
            .put("request_id", requestId)
            .put("response", inner)
        send(JSONObject().put("type", "control_response").put("response", response))
    }

    fun interrupt() {
        val id = "int-${requestCounter.incrementAndGet()}"
        val request = JSONObject().put("subtype", "interrupt")
        send(JSONObject().put("type", "control_request").put("request_id", id).put("request", request))
    }

    fun close() {
        closed = true
        isAlive = false
        runCatching { process?.destroyForcibly() }
        process = null
        runCatching { writer?.close() }
        writer = null
        runCatching { scope.cancel() }
    }

    private fun send(obj: JSONObject): Boolean {
        synchronized(writeLock) {
            val w = writer ?: return false
            return try {
                w.write(obj.toString())
                w.newLine()
                w.flush()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun readStdout(p: Process) {
        try {
            p.inputStream.bufferedReader(Charsets.UTF_8).use { reader: BufferedReader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    if (!trimmed.startsWith("{")) {
                        listener.onStderr(trimmed)
                        continue
                    }
                    val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                    handle(obj)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun readStderr(p: Process) {
        try {
            p.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) {
                        synchronized(stderrTail) {
                            stderrTail.addLast(line.take(300))
                            while (stderrTail.size > 12) stderrTail.removeFirst()
                        }
                        listener.onStderr(line)
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun handle(obj: JSONObject) {
        when (obj.optString("type")) {
            "system" -> {
                if (obj.optString("subtype") == "init") {
                    listener.onEvent(BridgeEvent.Init(obj.optString("session_id").ifBlank { null }, obj.optString("model").ifBlank { null }))
                }
            }
            "stream_event" -> {
                val ev = obj.optJSONObject("event") ?: return
                if (ev.optString("type") == "content_block_delta") {
                    val delta = ev.optJSONObject("delta") ?: return
                    if (delta.optString("type") == "text_delta") {
                        val text = delta.optString("text")
                        if (text.isNotEmpty()) listener.onEvent(BridgeEvent.TextDelta(text))
                    }
                }
            }
            "assistant" -> {
                val msg = obj.optJSONObject("message") ?: return
                val content = msg.optJSONArray("content") ?: return
                val texts = StringBuilder()
                val tools = ArrayList<ToolUseData>()
                for (i in 0 until content.length()) {
                    val b = content.optJSONObject(i) ?: continue
                    when (b.optString("type")) {
                        "text" -> texts.append(b.optString("text"))
                        "tool_use" -> tools.add(
                            ToolUseData(
                                id = b.optString("id"),
                                name = b.optString("name"),
                                inputJson = b.optJSONObject("input")?.toString() ?: "{}",
                            )
                        )
                    }
                }
                listener.onEvent(BridgeEvent.AssistantBlocks(texts.toString().ifEmpty { null }, tools))
            }
            "user" -> {
                val msg = obj.optJSONObject("message") ?: return
                val content = msg.optJSONArray("content") ?: return
                for (i in 0 until content.length()) {
                    val b = content.optJSONObject(i) ?: continue
                    if (b.optString("type") == "tool_result") {
                        listener.onEvent(
                            BridgeEvent.ToolResult(
                                toolUseId = b.optString("tool_use_id"),
                                content = flattenToolResult(b.opt("content")),
                                isError = b.optBoolean("is_error", false),
                            )
                        )
                    }
                }
            }
            "control_request" -> {
                val requestId = obj.optString("request_id")
                val req = obj.optJSONObject("request") ?: return
                when (req.optString("subtype")) {
                    "can_use_tool" -> {
                        listener.onEvent(
                            BridgeEvent.PermissionRequest(
                                requestId = requestId,
                                toolName = req.optString("tool_name"),
                                inputJson = req.optJSONObject("input")?.toString() ?: "{}",
                                description = req.optString("description").ifBlank { null }
                                    ?: req.optString("decision_reason").ifBlank { null },
                                suggestionsJson = req.optJSONArray("permission_suggestions")?.toString(),
                            )
                        )
                    }
                    else -> {
                        val response = JSONObject()
                            .put("subtype", "error")
                            .put("request_id", requestId)
                            .put("error", "PocketCode does not support control request '${req.optString("subtype")}'")
                        send(JSONObject().put("type", "control_response").put("response", response))
                    }
                }
            }
            "result" -> {
                val usage = obj.optJSONObject("usage") ?: JSONObject()
                listener.onEvent(
                    BridgeEvent.TurnResult(
                        isError = obj.optBoolean("is_error", false) || obj.optString("subtype").startsWith("error"),
                        resultText = obj.optString("result").ifBlank { null },
                        sessionId = obj.optString("session_id").ifBlank { null },
                        costUsd = obj.optDouble("total_cost_usd", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                        inputTokens = usage.optLong("input_tokens"),
                        outputTokens = usage.optLong("output_tokens"),
                        cacheReadTokens = usage.optLong("cache_read_input_tokens"),
                        cacheWriteTokens = usage.optLong("cache_creation_input_tokens"),
                        numTurns = obj.optInt("num_turns"),
                        durationMs = obj.optLong("duration_ms"),
                    )
                )
            }
            else -> {
                // rate_limit_event, control_response, tool_progress, etc. need no UI action.
            }
        }
    }

    private fun flattenToolResult(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is JSONArray -> {
            val sb = StringBuilder()
            for (i in 0 until value.length()) {
                val item = value.opt(i)
                when (item) {
                    is String -> sb.append(item)
                    is JSONObject -> {
                        when (item.optString("type")) {
                            "text" -> sb.append(item.optString("text"))
                            "image" -> sb.append("[image]")
                            else -> sb.append(item.toString())
                        }
                    }
                    else -> sb.append(item?.toString() ?: "")
                }
                if (i < value.length() - 1) sb.append('\n')
            }
            sb.toString()
        }
        is JSONObject -> value.toString()
        else -> value.toString()
    }
}
