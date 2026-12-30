package com.pocketcode.app.api

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A tiny local server that speaks the Anthropic Messages API and forwards to an
 * OpenAI-compatible /chat/completions endpoint (for example Groq).
 *
 * Claude Code is pointed at http://127.0.0.1:<port> through ANTHROPIC_BASE_URL.
 * The converter handles text streaming, tool calls (streamed argument deltas),
 * tool results, images, system prompts and token usage. Nothing leaves the phone
 * except the request that goes to the configured upstream endpoint.
 */
class OpenAiBridgeServer {

    data class Upstream(val baseUrl: String, val apiKey: String, val model: String)

    @Volatile
    private var upstream: Upstream? = null

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val pool = Executors.newCachedThreadPool()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var lastError: String? = null
        private set

    fun update(up: Upstream) {
        upstream = up
    }

    @Synchronized
    fun start(): Int {
        val existing = serverSocket
        if (existing != null && !existing.isClosed) return port
        val ss = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        port = ss.localPort
        serverSocket = ss
        acceptThread = Thread({ acceptLoop(ss) }, "pocketcode-openai-bridge").apply {
            isDaemon = true
            start()
        }
        return port
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            try {
                val socket = ss.accept()
                pool.execute { runCatching { handle(socket) } }
            } catch (_: Throwable) {
                if (ss.isClosed) break
            }
        }
    }

    // ---------- HTTP plumbing ----------

    private data class HttpRequest(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(Charsets.ISO_8859_1)
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 64 * 1024) return null
        }
        return out.toString(Charsets.ISO_8859_1)
    }

    private fun readRequest(input: BufferedInputStream): HttpRequest? {
        val first = readLine(input) ?: return null
        val parts = first.split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(body, read, len - read)
            if (n < 0) break
            read += n
        }
        return HttpRequest(method, path, headers, if (read == len) body else body.copyOf(read))
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 120_000
            val input = BufferedInputStream(s.getInputStream())
            val output = s.getOutputStream()
            val req = readRequest(input) ?: return
            when {
                req.method == "POST" && (req.path == "/v1/messages" || req.path.endsWith("/v1/messages")) -> handleMessages(req, output)
                req.method == "POST" && req.path.endsWith("/v1/messages/count_tokens") -> {
                    val n = (req.body.size / 4).coerceAtLeast(1)
                    writeJson(output, 200, JSONObject().put("input_tokens", n))
                }
                req.method == "GET" && req.path == "/health" -> writeJson(output, 200, JSONObject().put("ok", true).put("service", "pocketcode-openai-bridge"))
                else -> writeJson(output, 404, errorJson("not_found_error", "PocketCode converter: unknown path ${req.path}"))
            }
        }
    }

    private fun writeResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = if (status in 200..299) "OK" else "Error"
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nConnection: close\r\nCache-Control: no-cache\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun writeJson(output: OutputStream, status: Int, obj: JSONObject) {
        writeResponse(output, status, "application/json; charset=utf-8", obj.toString().toByteArray(Charsets.UTF_8))
    }

    private fun errorJson(type: String, message: String): JSONObject =
        JSONObject().put("type", "error").put("error", JSONObject().put("type", type).put("message", message))

    // ---------- /v1/messages ----------

    private fun handleMessages(req: HttpRequest, output: OutputStream) {
        val up = upstream
        if (up == null) {
            writeJson(output, 500, errorJson("api_error", "No upstream endpoint is configured"))
            return
        }
        val body = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (e: Throwable) {
            writeJson(output, 400, errorJson("invalid_request_error", "Invalid JSON body"))
            return
        }
        val model = up.model.ifBlank { body.optString("model") }
        val stream = body.optBoolean("stream", false)
        val openAiBody = try {
            convertRequest(body, model)
        } catch (e: Throwable) {
            writeJson(output, 400, errorJson("invalid_request_error", "Cannot convert request: ${e.message}"))
            return
        }
        val url = chatCompletionsUrl(up.baseUrl)
        val rb = Request.Builder()
            .url(url)
            .header("authorization", "Bearer ${up.apiKey}")
            .header("content-type", "application/json")
            .header("accept", if (stream) "text/event-stream" else "application/json")
            .post(openAiBody.toString().toRequestBody(JSON))
            .build()
        val resp: Response = try {
            client.newCall(rb).execute()
        } catch (e: Throwable) {
            lastError = e.message
            writeJson(output, 502, errorJson("api_error", "Could not reach the configured OpenAI-compatible endpoint: ${e.message ?: e.javaClass.simpleName}"))
            return
        }
        resp.use {
            if (!resp.isSuccessful) {
                val text = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                val (type, msg) = mapUpstreamError(resp.code, text)
                lastError = "HTTP ${resp.code}: $msg"
                writeJson(output, resp.code.coerceIn(400, 599), errorJson(type, msg))
                return
            }
            val source = resp.body?.source()
            if (source == null) {
                writeJson(output, 502, errorJson("api_error", "Empty response from upstream"))
                return
            }
            val messageId = "msg_" + UUID.randomUUID().toString().replace("-", "").take(20)
            try {
                if (stream) {
                    writeResponseHead(output)
                    val sink = SseSink(output, messageId, model)
                    pump(source, sink)
                    sink.complete()
                } else {
                    val sink = CollectSink(messageId, model)
                    pump(source, sink)
                    writeJson(output, 200, sink.result())
                }
            } catch (e: Throwable) {
                lastError = e.message
                if (stream) {
                    // Headers are already out; report through the event stream.
                    runCatching {
                        output.write("event: error\ndata: ${errorJson("api_error", e.message ?: "Converter error")}\n\n".toByteArray(Charsets.UTF_8))
                        output.flush()
                    }
                } else {
                    runCatching { writeJson(output, 502, errorJson("api_error", e.message ?: "Converter error")) }
                }
            }
        }
    }

    private fun writeResponseHead(output: OutputStream) {
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.flush()
    }

    private fun chatCompletionsUrl(baseUrl: String): String {
        val b = baseUrl.trim().trimEnd('/')
        if (b.endsWith("/chat/completions")) return b
        if (b.endsWith("/v1")) return "$b/chat/completions"
        return "$b/v1/chat/completions"
    }

    private fun mapUpstreamError(code: Int, body: String): Pair<String, String> {
        val msg = runCatching {
            val o = JSONObject(body)
            val err = o.opt("error")
            when (err) {
                is JSONObject -> err.optString("message").ifBlank { body }
                is String -> err
                else -> o.optString("message").ifBlank { body }
            }
        }.getOrDefault(body).ifBlank { "HTTP $code" }.take(600)
        val type = when (code) {
            401 -> "authentication_error"
            403 -> "permission_error"
            404 -> "not_found_error"
            429 -> "rate_limit_error"
            400, 422 -> "invalid_request_error"
            529 -> "overloaded_error"
            else -> "api_error"
        }
        return type to msg
    }

    // ---------- Anthropic -> OpenAI request ----------

    fun convertRequest(anthropic: JSONObject, model: String): JSONObject {
        val out = JSONObject()
        out.put("model", model)
        val maxTokens = anthropic.optInt("max_tokens", 4096)
        out.put("max_tokens", maxTokens.coerceIn(1, 8192))
        if (anthropic.has("temperature")) out.put("temperature", anthropic.optDouble("temperature"))
        if (anthropic.has("top_p")) out.put("top_p", anthropic.optDouble("top_p"))
        if (anthropic.has("stop_sequences")) out.put("stop", anthropic.optJSONArray("stop_sequences"))
        out.put("stream", true)
        out.put("stream_options", JSONObject().put("include_usage", true))

        val messages = JSONArray()

        // System prompt
        val system = anthropic.opt("system")
        val systemText = when (system) {
            is String -> system
            is JSONArray -> (0 until system.length()).mapNotNull { i ->
                val b = system.optJSONObject(i) ?: return@mapNotNull null
                if (b.optString("type") == "text") b.optString("text") else null
            }.joinToString("\n")
            else -> null
        }
        if (!systemText.isNullOrBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemText))
        }

        val inMessages = anthropic.optJSONArray("messages") ?: JSONArray()
        for (i in 0 until inMessages.length()) {
            val m = inMessages.optJSONObject(i) ?: continue
            val role = m.optString("role")
            val content = m.opt("content")
            if (content is String) {
                messages.put(JSONObject().put("role", role).put("content", content))
                continue
            }
            if (content !is JSONArray) continue

            if (role == "assistant") {
                val text = StringBuilder()
                val toolCalls = JSONArray()
                for (j in 0 until content.length()) {
                    val b = content.optJSONObject(j) ?: continue
                    when (b.optString("type")) {
                        "text" -> text.append(b.optString("text"))
                        "tool_use" -> {
                            val input = b.optJSONObject("input") ?: JSONObject()
                            toolCalls.put(
                                JSONObject()
                                    .put("id", b.optString("id"))
                                    .put("type", "function")
                                    .put("function", JSONObject().put("name", b.optString("name")).put("arguments", input.toString()))
                            )
                        }
                    }
                }
                val msg = JSONObject().put("role", "assistant")
                if (text.isNotEmpty()) msg.put("content", text.toString()) else msg.put("content", JSONObject.NULL)
                if (toolCalls.length() > 0) msg.put("tool_calls", toolCalls)
                val hasContent = text.isNotEmpty() || toolCalls.length() > 0
                if (hasContent) messages.put(msg)
            } else {
                // user message: tool results become role=tool messages, the rest becomes the user message.
                val parts = JSONArray()
                val textOnly = StringBuilder()
                var hasImage = false
                for (j in 0 until content.length()) {
                    val b = content.optJSONObject(j) ?: continue
                    when (b.optString("type")) {
                        "tool_result" -> {
                            val resultText = flattenContent(b.opt("content"))
                            messages.put(
                                JSONObject()
                                    .put("role", "tool")
                                    .put("tool_call_id", b.optString("tool_use_id"))
                                    .put("content", resultText.ifEmpty { "(no output)" })
                            )
                        }
                        "text" -> {
                            val t = b.optString("text")
                            textOnly.append(t)
                            parts.put(JSONObject().put("type", "text").put("text", t))
                        }
                        "image" -> {
                            val src = b.optJSONObject("source")
                            if (src != null && src.optString("type") == "base64") {
                                hasImage = true
                                val url = "data:${src.optString("media_type", "image/png")};base64,${src.optString("data")}"
                                parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
                            }
                        }
                    }
                }
                if (hasImage) {
                    messages.put(JSONObject().put("role", "user").put("content", parts))
                } else if (textOnly.isNotEmpty()) {
                    messages.put(JSONObject().put("role", "user").put("content", textOnly.toString()))
                }
            }
        }
        out.put("messages", messages)

        // Tools
        val tools = anthropic.optJSONArray("tools")
        if (tools != null && tools.length() > 0) {
            val oaTools = JSONArray()
            for (i in 0 until tools.length()) {
                val t = tools.optJSONObject(i) ?: continue
                val name = t.optString("name")
                val schema = t.optJSONObject("input_schema") ?: continue
                if (name.isBlank()) continue
                oaTools.put(
                    JSONObject().put("type", "function").put(
                        "function",
                        JSONObject()
                            .put("name", name)
                            .put("description", t.optString("description"))
                            .put("parameters", schema)
                    )
                )
            }
            if (oaTools.length() > 0) {
                out.put("tools", oaTools)
                val tc = anthropic.optJSONObject("tool_choice")
                if (tc != null) {
                    when (tc.optString("type")) {
                        "auto" -> out.put("tool_choice", "auto")
                        "any" -> out.put("tool_choice", "required")
                        "none" -> out.put("tool_choice", "none")
                        "tool" -> out.put(
                            "tool_choice",
                            JSONObject().put("type", "function").put("function", JSONObject().put("name", tc.optString("name")))
                        )
                    }
                }
            }
        }
        return out
    }

    private fun flattenContent(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is JSONArray -> {
            val sb = StringBuilder()
            for (i in 0 until value.length()) {
                val item = value.opt(i)
                when (item) {
                    is String -> sb.append(item)
                    is JSONObject -> {
                        if (item.optString("type") == "text") sb.append(item.optString("text"))
                        else if (item.optString("type") == "image") sb.append("[image]")
                        else sb.append(item.toString())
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

    // ---------- OpenAI stream -> Anthropic events ----------

    private interface Sink {
        fun onStart()
        fun onTextStart(index: Int)
        fun onTextDelta(index: Int, text: String)
        fun onToolStart(index: Int, id: String, name: String)
        fun onToolArgsDelta(index: Int, args: String)
        fun onBlockStop(index: Int)
        fun onFinish(stopReason: String, inputTokens: Long, outputTokens: Long, cacheReadTokens: Long, cacheWriteTokens: Long)
    }

    private fun pump(source: BufferedSource, sink: Sink) {
        sink.onStart()
        val toolBlockIndex = HashMap<Int, Int>()
        var openBlockIndex = -1
        var openBlockText = false
        var nextIndex = 0
        var hasToolCalls = false
        var stopReason = "end_turn"
        var inputTokens = 0L
        var outputTokens = 0L
        var cacheRead = 0L
        var finished = false

        fun closeOpen() {
            if (openBlockIndex >= 0) {
                sink.onBlockStop(openBlockIndex)
                openBlockIndex = -1
                openBlockText = false
            }
        }

        while (true) {
            val line = source.readUtf8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
            if (!trimmed.startsWith("data:")) continue
            val payload = trimmed.removePrefix("data:").trim()
            if (payload == "[DONE]") break
            val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue

            if (obj.has("error") && !obj.isNull("error")) {
                val err = obj.opt("error")
                val msg = when (err) {
                    is JSONObject -> err.optString("message").ifBlank { err.toString() }
                    else -> err.toString()
                }
                throw IllegalStateException("Upstream error: $msg")
            }

            val usage = obj.optJSONObject("usage") ?: obj.optJSONObject("x_groq")?.optJSONObject("usage")
            if (usage != null) {
                if (usage.has("prompt_tokens")) inputTokens = usage.optLong("prompt_tokens")
                if (usage.has("completion_tokens")) outputTokens = usage.optLong("completion_tokens")
                usage.optJSONObject("prompt_tokens_details")?.let { d ->
                    if (d.has("cached_tokens")) cacheRead = d.optLong("cached_tokens")
                }
            }

            val choices = obj.optJSONArray("choices") ?: continue
            val choice = choices.optJSONObject(0) ?: continue
            val delta = choice.optJSONObject("delta")
            if (delta != null) {
                if (delta.has("content") && !delta.isNull("content")) {
                    val text = delta.optString("content")
                    if (text.isNotEmpty()) {
                        if (!openBlockText) {
                            closeOpen()
                            openBlockIndex = nextIndex++
                            openBlockText = true
                            sink.onTextStart(openBlockIndex)
                        }
                        sink.onTextDelta(openBlockIndex, text)
                    }
                }
                val toolCalls = delta.optJSONArray("tool_calls")
                if (toolCalls != null) {
                    for (i in 0 until toolCalls.length()) {
                        val tc = toolCalls.optJSONObject(i) ?: continue
                        val idx = tc.optInt("index", 0)
                        val fn = tc.optJSONObject("function")
                        var blockIdx = toolBlockIndex[idx]
                        if (blockIdx == null) {
                            closeOpen()
                            blockIdx = nextIndex++
                            toolBlockIndex[idx] = blockIdx
                            hasToolCalls = true
                            openBlockIndex = blockIdx
                            openBlockText = false
                            val id = tc.optString("id").ifBlank { "toolu_pc_$idx" }
                            val name = fn?.optString("name").orEmpty().ifBlank { "tool" }
                            sink.onToolStart(blockIdx, id, name)
                        }
                        val args = fn?.optString("arguments").orEmpty()
                        if (args.isNotEmpty()) sink.onToolArgsDelta(blockIdx, args)
                    }
                }
            }
            val fr = choice.optString("finish_reason")
            if (fr.isNotBlank() && fr != "null") {
                stopReason = when (fr) {
                    "tool_calls", "function_call" -> "tool_use"
                    "length" -> "max_tokens"
                    else -> "end_turn"
                }
                if (fr == "stop" && hasToolCalls) stopReason = "tool_use"
                finished = true
            }
        }
        closeOpen()
        if (!finished && hasToolCalls) stopReason = "tool_use"
        sink.onFinish(stopReason, inputTokens, outputTokens, cacheRead, 0)
    }

    private class SseSink(private val out: OutputStream, private val messageId: String, private val model: String) : Sink {
        private fun sse(event: String, data: JSONObject) {
            out.write("event: $event\ndata: $data\n\n".toByteArray(Charsets.UTF_8))
            out.flush()
        }

        override fun onStart() {
            val message = JSONObject()
                .put("id", messageId)
                .put("type", "message")
                .put("role", "assistant")
                .put("model", model)
                .put("content", JSONArray())
                .put("stop_reason", JSONObject.NULL)
                .put("stop_sequence", JSONObject.NULL)
                .put("usage", JSONObject().put("input_tokens", 0).put("output_tokens", 0))
            sse("message_start", JSONObject().put("type", "message_start").put("message", message))
        }

        override fun onTextStart(index: Int) {
            sse(
                "content_block_start",
                JSONObject().put("type", "content_block_start").put("index", index)
                    .put("content_block", JSONObject().put("type", "text").put("text", ""))
            )
        }

        override fun onTextDelta(index: Int, text: String) {
            sse(
                "content_block_delta",
                JSONObject().put("type", "content_block_delta").put("index", index)
                    .put("delta", JSONObject().put("type", "text_delta").put("text", text))
            )
        }

        override fun onToolStart(index: Int, id: String, name: String) {
            sse(
                "content_block_start",
                JSONObject().put("type", "content_block_start").put("index", index)
                    .put(
                        "content_block",
                        JSONObject().put("type", "tool_use").put("id", id).put("name", name).put("input", JSONObject())
                    )
            )
        }

        override fun onToolArgsDelta(index: Int, args: String) {
            sse(
                "content_block_delta",
                JSONObject().put("type", "content_block_delta").put("index", index)
                    .put("delta", JSONObject().put("type", "input_json_delta").put("partial_json", args))
            )
        }

        override fun onBlockStop(index: Int) {
            sse("content_block_stop", JSONObject().put("type", "content_block_stop").put("index", index))
        }

        private var finalStop: String = "end_turn"
        private var finalIn = 0L
        private var finalOut = 0L
        private var finalCache = 0L
        private var finalCacheWrite = 0L

        override fun onFinish(stopReason: String, inputTokens: Long, outputTokens: Long, cacheReadTokens: Long, cacheWriteTokens: Long) {
            finalStop = stopReason
            finalIn = inputTokens
            finalOut = outputTokens
            finalCache = cacheReadTokens
            finalCacheWrite = cacheWriteTokens
        }

        fun complete() {
            val usage = JSONObject()
                .put("input_tokens", finalIn)
                .put("output_tokens", finalOut)
                .put("cache_read_input_tokens", finalCache)
                .put("cache_creation_input_tokens", finalCacheWrite)
            sse(
                "message_delta",
                JSONObject().put("type", "message_delta")
                    .put("delta", JSONObject().put("stop_reason", finalStop).put("stop_sequence", JSONObject.NULL))
                    .put("usage", usage)
            )
            sse("message_stop", JSONObject().put("type", "message_stop"))
        }
    }

    private class CollectSink(private val messageId: String, private val model: String) : Sink {
        private class Block(val type: String, val text: StringBuilder = StringBuilder(), val id: String = "", val name: String = "")
        private val blocks = ArrayList<Block>()
        private var stopReason = "end_turn"
        private var inputTokens = 0L
        private var outputTokens = 0L
        private var cacheRead = 0L

        override fun onStart() {}
        override fun onTextStart(index: Int) { blocks.add(index, Block("text")) }
        override fun onTextDelta(index: Int, text: String) { blocks.getOrNull(index)?.text?.append(text) }
        override fun onToolStart(index: Int, id: String, name: String) { blocks.add(index, Block("tool_use", id = id, name = name)) }
        override fun onToolArgsDelta(index: Int, args: String) { blocks.getOrNull(index)?.text?.append(args) }
        override fun onBlockStop(index: Int) {}

        override fun onFinish(stopReason: String, inputTokens: Long, outputTokens: Long, cacheReadTokens: Long, cacheWriteTokens: Long) {
            this.stopReason = stopReason
            this.inputTokens = inputTokens
            this.outputTokens = outputTokens
            this.cacheRead = cacheReadTokens
        }

        fun result(): JSONObject {
            val content = JSONArray()
            for (b in blocks) {
                if (b.type == "text") {
                    content.put(JSONObject().put("type", "text").put("text", b.text.toString()))
                } else {
                    val inputObj = runCatching { JSONObject(b.text.toString()) }.getOrDefault(JSONObject())
                    content.put(JSONObject().put("type", "tool_use").put("id", b.id).put("name", b.name).put("input", inputObj))
                }
            }
            return JSONObject()
                .put("id", messageId)
                .put("type", "message")
                .put("role", "assistant")
                .put("model", model)
                .put("content", content)
                .put("stop_reason", stopReason)
                .put("stop_sequence", JSONObject.NULL)
                .put(
                    "usage",
                    JSONObject().put("input_tokens", inputTokens).put("output_tokens", outputTokens)
                        .put("cache_read_input_tokens", cacheRead)
                )
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
