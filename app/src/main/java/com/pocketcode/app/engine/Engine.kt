package com.pocketcode.app.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.pocketcode.app.api.ConnectionTester
import com.pocketcode.app.api.OpenAiBridgeServer
import com.pocketcode.app.bridge.BridgeEvent
import com.pocketcode.app.bridge.ClaudeBridge
import com.pocketcode.app.bridge.SessionStore
import com.pocketcode.app.core.ApiConfig
import com.pocketcode.app.core.AppError
import com.pocketcode.app.core.Block
import com.pocketcode.app.core.ChatMessage
import com.pocketcode.app.core.ChatSession
import com.pocketcode.app.core.ErrorKind
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.PermissionRequestData
import com.pocketcode.app.core.Prefs
import com.pocketcode.app.core.ProviderMode
import com.pocketcode.app.core.RuntimeStatus
import com.pocketcode.app.core.Stage
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.TestResult
import com.pocketcode.app.core.Usage
import com.pocketcode.app.core.t
import com.pocketcode.app.runtime.ProotRuntime
import com.pocketcode.app.runtime.RuntimeManager
import com.pocketcode.app.runtime.SetupException
import com.pocketcode.app.service.PocketCodeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class UiError(val kind: ErrorKind, val message: String, val detail: String? = null, val fix: FixAction? = null)

/**
 * Single owner of app state: runtime setup, API settings, sessions and the live Claude Code process.
 * The UI reads StateFlows from here; the foreground service only keeps the process alive.
 */
class Engine private constructor(appContext: Context) {

    val context: Context = appContext.applicationContext
    val prefs = Prefs(context)
    val runtime = ProotRuntime(context)
    val runtimeManager = RuntimeManager(context, runtime)
    private val sessionStore = SessionStore(context)
    private val converter = OpenAiBridgeServer()
    private val tester = ConnectionTester()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val config: StateFlow<ApiConfig> = prefs.config
    val language = prefs.language
    val theme = prefs.theme

    private val _runtimeStatus = MutableStateFlow(RuntimeStatus())
    val runtimeStatus: StateFlow<RuntimeStatus> = _runtimeStatus

    private val _sessions = MutableStateFlow<List<ChatSession>>(emptyList())
    val sessions: StateFlow<List<ChatSession>> = _sessions

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _permissions = MutableStateFlow<List<PermissionRequestData>>(emptyList())
    val permissions: StateFlow<List<PermissionRequestData>> = _permissions

    private val _uiError = MutableStateFlow<UiError?>(null)
    val uiError: StateFlow<UiError?> = _uiError

    private var setupJob: Job? = null
    private var bridge: ClaudeBridge? = null
    private var bridgeSessionId: String? = null

    // Streaming state for the active turn (main thread only).
    private var streamMsgId: String? = null
    private var streamTextBlock: Int = -1
    private var deltaSinceAssistant: Boolean = false
    private var turnGotAssistantOutput: Boolean = false
    private var sawInitThisProcess: Boolean = false
    private var resumeWasRequested: Boolean = false
    private var stopWatchdog: Job? = null
    private var serviceActive: Boolean = false

    init {
        _sessions.value = sessionStore.loadAll()
        _activeSessionId.value = _sessions.value.firstOrNull()?.id
    }

    // ---------------- Runtime setup ----------------

    fun startSetup() = startSetupInternal(redownload = false, reinstallClaude = false)

    fun retrySetup(fix: FixAction?) {
        when (fix) {
            FixAction.REDOWNLOAD -> startSetupInternal(redownload = true, reinstallClaude = false)
            FixAction.REINSTALL_CLAUDE -> startSetupInternal(redownload = false, reinstallClaude = true)
            else -> startSetupInternal(redownload = false, reinstallClaude = false)
        }
    }

    private fun startSetupInternal(redownload: Boolean, reinstallClaude: Boolean) {
        if (setupJob?.isActive == true) return
        _runtimeStatus.value = RuntimeStatus(Stage.CHECKING, 0f)
        setupJob = scope.launch {
            try {
                runtimeManager.ensureInstalled(reinstallClaude = reinstallClaude, redownload = redownload) { st ->
                    _runtimeStatus.value = st
                }
                if (_runtimeStatus.value.stage == Stage.READY) {
                    ensureConverter()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: SetupException) {
                _runtimeStatus.value = RuntimeStatus(Stage.ERROR, 0f, null, null, e.error)
            } catch (e: Throwable) {
                _runtimeStatus.value = RuntimeStatus(
                    Stage.ERROR, 0f, null, null,
                    AppError(ErrorKind.UNKNOWN, e.message ?: e.javaClass.simpleName, FixAction.RETRY)
                )
            }
        }
    }

    fun isRuntimeReady(): Boolean = _runtimeStatus.value.stage == Stage.READY

    // ---------------- Settings ----------------

    fun saveConfig(newConfig: ApiConfig) {
        prefs.saveConfig(newConfig)
        // The Claude process reads endpoint settings from its environment at start.
        closeBridge(finalizeAsStopped = false)
        if (_busy.value) {
            _busy.value = false
            setServiceActive(false)
        }
        ensureConverter()
    }

    fun setLanguage(lang: com.pocketcode.app.core.AppLanguage) = prefs.setLanguage(lang)
    fun setTheme(mode: com.pocketcode.app.core.ThemeMode) = prefs.setTheme(mode)

    suspend fun testConnection(cfg: ApiConfig): TestResult = tester.test(cfg)

    private fun ensureConverter(): Int? {
        val cfg = config.value
        if (cfg.mode != ProviderMode.OPENAI) return null
        converter.update(OpenAiBridgeServer.Upstream(ApiConfig.normalizeOpenAiBase(cfg.baseUrl), cfg.apiKey, cfg.model))
        return try {
            converter.start()
        } catch (t: Throwable) {
            null
        }
    }

    // ---------------- Sessions ----------------

    fun newChat() {
        if (_busy.value) return
        closeBridge(finalizeAsStopped = false)
        _activeSessionId.value = null
        _uiError.value = null
    }

    fun selectSession(id: String) {
        if (_busy.value) return
        if (id == _activeSessionId.value) return
        closeBridge(finalizeAsStopped = false)
        _activeSessionId.value = id
        _uiError.value = null
    }

    fun deleteSession(id: String) {
        if (_busy.value && bridgeSessionId == id) return
        closeBridge(finalizeAsStopped = false)
        sessionStore.delete(id)
        _sessions.value = _sessions.value.filter { it.id != id }
        if (_activeSessionId.value == id) _activeSessionId.value = _sessions.value.firstOrNull()?.id
    }

    fun dismissUiError() {
        _uiError.value = null
    }

    private fun createSession(): ChatSession {
        val now = System.currentTimeMillis()
        val s = ChatSession(id = UUID.randomUUID().toString(), title = Str.NewChat.t(language.value), createdAt = now, updatedAt = now)
        putSession(s)
        _activeSessionId.value = s.id
        return s
    }

    private fun putSession(session: ChatSession) {
        val list = _sessions.value.toMutableList()
        val i = list.indexOfFirst { it.id == session.id }
        if (i >= 0) list[i] = session else list.add(0, session)
        list.sortByDescending { it.updatedAt }
        _sessions.value = list
    }

    private fun updateSession(id: String, transform: (ChatSession) -> ChatSession) {
        val cur = _sessions.value.firstOrNull { it.id == id } ?: return
        putSession(transform(cur))
    }

    private fun session(id: String): ChatSession? = _sessions.value.firstOrNull { it.id == id }

    // ---------------- Sending ----------------

    fun sendMessage(text: String, attachments: List<Uri> = emptyList()) {
        if (_busy.value) return
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        scope.launch {
            val cfg = config.value
            if (_runtimeStatus.value.stage != Stage.READY) {
                _uiError.value = UiError(ErrorKind.UNKNOWN, Str.RuntimeNotReady.t(language.value), null, null)
                return@launch
            }
            if (!cfg.isComplete) {
                _uiError.value = UiError(ErrorKind.API_CONFIG, Str.ApiIncomplete.t(language.value), null, FixAction.OPEN_SETTINGS)
                return@launch
            }
            _uiError.value = null
            var s = _activeSessionId.value?.let { session(it) } ?: createSession()

            val notes = withContext(Dispatchers.IO) { copyAttachments(attachments) }
            val prompt = buildString {
                append(if (trimmed.isEmpty()) "Look at the attached file." else trimmed)
                for (note in notes) append("\n\n[Attached file saved in your workspace: ").append(note).append("]")
            }

            val now = System.currentTimeMillis()
            val userMsg = ChatMessage(id = UUID.randomUUID().toString(), role = "user", blocks = listOf(Block.Text(trimmed.ifEmpty { notes.joinToString("\n") })), ts = now)
            s = s.copy(
                title = if (s.messages.none { it.role == "user" }) makeTitle(trimmed.ifEmpty { notes.firstOrNull()?.substringAfterLast('/') ?: Str.NewChat.t(language.value) }) else s.title,
                messages = s.messages + userMsg,
                updatedAt = now,
            )
            putSession(s)

            resetStreamState()
            try {
                ensureBridge(s, cfg)
            } catch (e: Throwable) {
                appendAssistantError(s.id, Str.StartFailed.t(language.value) + " " + (e.message ?: ""))
                return@launch
            }
            _busy.value = true
            setServiceActive(true)
            val sent = bridge?.sendUserMessage(prompt) ?: false
            if (!sent) {
                handleProcessExit(s.id, -1, "Could not write to Claude Code input.")
            }
        }
    }

    private fun resetStreamState() {
        streamMsgId = null
        streamTextBlock = -1
        deltaSinceAssistant = false
        turnGotAssistantOutput = false
    }

    private fun makeTitle(text: String): String {
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: Str.NewChat.t(language.value)
        return if (line.length <= 48) line else line.take(47).trimEnd() + "…"
    }

    private fun copyAttachments(uris: List<Uri>): List<String> {
        if (uris.isEmpty()) return emptyList()
        val uploads = File(runtime.rootfs, "root/workspace/uploads")
        uploads.mkdirs()
        val out = ArrayList<String>()
        for (uri in uris) {
            try {
                var name = "file"
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = c.getString(idx) ?: name
                    }
                }
                name = name.replace(Regex("[^A-Za-z0-9._\\-\\u0600-\\u06FF]"), "_").ifBlank { "file" }
                var target = File(uploads, name)
                if (target.exists()) target = File(uploads, "${System.currentTimeMillis()}_$name")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                if (target.exists()) out.add("/root/workspace/uploads/${target.name}")
            } catch (_: Throwable) {
                // Skip files that cannot be read.
            }
        }
        return out
    }

    private fun buildClaudeEnv(cfg: ApiConfig): Map<String, String> {
        val env = HashMap<String, String>()
        val baseUrl: String
        val token: String
        if (cfg.mode == ProviderMode.OPENAI) {
            val port = ensureConverter() ?: throw IllegalStateException("The local converter could not start.")
            baseUrl = "http://127.0.0.1:$port"
            token = "pocketcode-local"
            converter.update(OpenAiBridgeServer.Upstream(ApiConfig.normalizeOpenAiBase(cfg.baseUrl), cfg.apiKey, cfg.model))
        } else {
            baseUrl = ApiConfig.normalizeAnthropicBase(cfg.baseUrl)
            token = cfg.apiKey
        }
        env["ANTHROPIC_BASE_URL"] = baseUrl
        env["ANTHROPIC_AUTH_TOKEN"] = token
        env["ANTHROPIC_MODEL"] = cfg.model
        // Small helper calls (titles, summaries) should use the same configured model.
        env["ANTHROPIC_SMALL_FAST_MODEL"] = cfg.model
        env["ANTHROPIC_DEFAULT_HAIKU_MODEL"] = cfg.model
        // Keep background network and telemetry traffic off to save tokens and battery.
        env["CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC"] = "1"
        env["DISABLE_TELEMETRY"] = "1"
        env["DISABLE_ERROR_REPORTING"] = "1"
        env["DISABLE_AUTOUPDATER"] = "1"
        env["DISABLE_BUG_COMMAND"] = "1"
        return env
    }

    private fun ensureBridge(session: ChatSession, cfg: ApiConfig) {
        val existing = bridge
        if (existing != null && existing.isAlive && bridgeSessionId == session.id) return
        closeBridge(finalizeAsStopped = false)
        val env = buildClaudeEnv(cfg)
        val sessionId = session.id
        resumeWasRequested = !session.claudeSessionId.isNullOrBlank()
        sawInitThisProcess = false
        val b = ClaudeBridge(
            runtime = runtime,
            extraEnv = env,
            resumeSessionId = session.claudeSessionId,
            listener = object : ClaudeBridge.Listener {
                override fun onEvent(event: BridgeEvent) {
                    scope.launch { handleBridgeEvent(sessionId, event) }
                }
                override fun onStderr(line: String) {
                    // stderr is kept by the bridge for error details only.
                }
            },
        )
        bridge = b
        bridgeSessionId = sessionId
        b.start()
    }

    private fun closeBridge(finalizeAsStopped: Boolean) {
        stopWatchdog?.cancel()
        stopWatchdog = null
        val b = bridge
        bridge = null
        bridgeSessionId = null
        b?.close()
        _permissions.value = emptyList()
        if (finalizeAsStopped) {
            val wasBusy = _busy.value
            _busy.value = false
            if (wasBusy) setServiceActive(false)
        }
    }

    private fun setServiceActive(active: Boolean) {
        serviceActive = active
        runCatching { PocketCodeService.setActive(context, active) }
    }

    // ---------------- Bridge events ----------------

    private fun handleBridgeEvent(sessionId: String, ev: BridgeEvent) {
        val isLiveSession = sessionId == bridgeSessionId
        when (ev) {
            is BridgeEvent.Init -> {
                if (!isLiveSession) return
                sawInitThisProcess = true
                if (!ev.sessionId.isNullOrBlank()) {
                    updateSession(sessionId) { it.copy(claudeSessionId = ev.sessionId, updatedAt = System.currentTimeMillis()) }
                }
            }
            is BridgeEvent.TextDelta -> {
                if (!isLiveSession) return
                appendStreamingText(sessionId, ev.text)
                deltaSinceAssistant = true
                turnGotAssistantOutput = true
            }
            is BridgeEvent.AssistantBlocks -> {
                if (!isLiveSession) return
                if (!ev.text.isNullOrEmpty() && !deltaSinceAssistant) {
                    appendStreamingText(sessionId, ev.text)
                    turnGotAssistantOutput = true
                }
                if (ev.toolUses.isNotEmpty()) {
                    ensureStreamingMessage(sessionId)
                    updateStreamingBlocks(sessionId) { blocks ->
                        val list = blocks.toMutableList()
                        for (t in ev.toolUses) {
                            if (list.none { it is Block.ToolUse && it.id == t.id }) {
                                list.add(Block.ToolUse(id = t.id, name = t.name, inputJson = t.inputJson, running = true))
                            }
                        }
                        list
                    }
                    turnGotAssistantOutput = true
                    streamTextBlock = -1
                }
                deltaSinceAssistant = false
            }
            is BridgeEvent.ToolResult -> {
                val cur = session(sessionId) ?: return
                var changed = false
                val msgs = cur.messages.map { m ->
                    if (m.blocks.any { it is Block.ToolUse && it.id == ev.toolUseId && (it.running || it.result == null) }) {
                        changed = true
                        m.copy(blocks = m.blocks.map { b ->
                            if (b is Block.ToolUse && b.id == ev.toolUseId) {
                                b.copy(result = ev.content, isError = ev.isError, running = false)
                            } else b
                        })
                    } else m
                }
                if (changed) {
                    val updated = cur.copy(messages = msgs, updatedAt = System.currentTimeMillis())
                    putSession(updated)
                    sessionStore.save(updated)
                }
            }
            is BridgeEvent.PermissionRequest -> {
                if (!isLiveSession) return
                val req = PermissionRequestData(
                    requestId = ev.requestId,
                    toolName = ev.toolName,
                    description = ev.description,
                    inputJson = ev.inputJson,
                    suggestionsJson = ev.suggestionsJson,
                )
                _permissions.value = _permissions.value + req
            }
            is BridgeEvent.TurnResult -> {
                if (!isLiveSession) return
                onTurnResult(sessionId, ev)
            }
            is BridgeEvent.Exited -> {
                if (!isLiveSession) return
                handleProcessExit(sessionId, ev.code, ev.stderrTail)
            }
        }
    }

    private fun ensureStreamingMessage(sessionId: String): String {
        streamMsgId?.let { id ->
            if (session(sessionId)?.messages?.any { it.id == id } == true) return id
        }
        val id = UUID.randomUUID().toString()
        streamMsgId = id
        streamTextBlock = -1
        updateSession(sessionId) { s ->
            s.copy(messages = s.messages + ChatMessage(id = id, role = "assistant", blocks = emptyList()), updatedAt = System.currentTimeMillis())
        }
        return id
    }

    private fun appendStreamingText(sessionId: String, text: String) {
        if (text.isEmpty()) return
        ensureStreamingMessage(sessionId)
        val msgId = streamMsgId ?: return
        val cur = session(sessionId) ?: return
        val msgs = cur.messages.map { m ->
            if (m.id != msgId) m else {
                val blocks = m.blocks.toMutableList()
                var idx = streamTextBlock
                if (idx < 0 || idx >= blocks.size || blocks[idx] !is Block.Text) {
                    blocks.add(Block.Text(""))
                    idx = blocks.size - 1
                    streamTextBlock = idx
                }
                val existing = (blocks[idx] as Block.Text).text
                blocks[idx] = Block.Text(existing + text)
                m.copy(blocks = blocks)
            }
        }
        putSession(cur.copy(messages = msgs, updatedAt = System.currentTimeMillis()))
    }

    private fun updateStreamingBlocks(sessionId: String, transform: (List<Block>) -> List<Block>) {
        val msgId = streamMsgId ?: return
        val cur = session(sessionId) ?: return
        val msgs = cur.messages.map { m -> if (m.id == msgId) m.copy(blocks = transform(m.blocks)) else m }
        putSession(cur.copy(messages = msgs, updatedAt = System.currentTimeMillis()))
    }

    private fun onTurnResult(sessionId: String, ev: BridgeEvent.TurnResult) {
        val cur = session(sessionId) ?: return
        // Close any tool cards that are still marked as running.
        val closedMsgs = cur.messages.map { m ->
            if (m.blocks.any { it is Block.ToolUse && it.running }) {
                m.copy(blocks = m.blocks.map { b -> if (b is Block.ToolUse && b.running) b.copy(running = false) else b })
            } else m
        }
        var s = cur.copy(messages = closedMsgs)
        s = s.copy(
            claudeSessionId = ev.sessionId ?: s.claudeSessionId,
            usage = s.usage.copy(
                inputTokens = s.usage.inputTokens + ev.inputTokens,
                outputTokens = s.usage.outputTokens + ev.outputTokens,
                cacheReadTokens = s.usage.cacheReadTokens + ev.cacheReadTokens,
                cacheWriteTokens = s.usage.cacheWriteTokens + ev.cacheWriteTokens,
                costUsd = s.usage.costUsd + ev.costUsd,
                turns = s.usage.turns + 1,
            ),
            updatedAt = System.currentTimeMillis(),
        )

        val lang = language.value
        if (ev.isError) {
            val detail = ev.resultText
            val msg = if (resumeWasRequested && !sawInitThisProcess) {
                Str.SessionExpired.t(lang)
            } else {
                Str.TurnFailed.t(lang) + (if (!detail.isNullOrBlank()) " $detail" else "")
            }
            if (!turnGotAssistantOutput || detail != null) {
                s = s.copy(messages = s.messages + ChatMessage(id = UUID.randomUUID().toString(), role = "assistant", blocks = listOf(Block.Text(msg)), isError = true))
            }
            _uiError.value = UiError(ErrorKind.PROCESS, Str.TurnFailed.t(lang), detail, null)
        } else if (!turnGotAssistantOutput && !ev.resultText.isNullOrBlank()) {
            s = s.copy(messages = s.messages + ChatMessage(id = UUID.randomUUID().toString(), role = "assistant", blocks = listOf(Block.Text(ev.resultText))))
        }
        putSession(s)
        sessionStore.save(s)
        _busy.value = false
        setServiceActive(false)
        resetStreamState()
    }

    private fun handleProcessExit(sessionId: String, code: Int, stderrTail: String) {
        if (bridgeSessionId != sessionId) return
        val wasBusy = _busy.value
        bridge = null
        bridgeSessionId = null
        _permissions.value = emptyList()
        if (wasBusy) {
            val lang = language.value
            val cur = session(sessionId)
            if (cur != null) {
                val closedMsgs = cur.messages.map { m ->
                    if (m.blocks.any { it is Block.ToolUse && it.running }) {
                        m.copy(blocks = m.blocks.map { b -> if (b is Block.ToolUse && b.running) b.copy(running = false, isError = true) else b })
                    } else m
                }
                var s = cur.copy(messages = closedMsgs)
                if (!turnGotAssistantOutput) {
                    val detail = stderrTail.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("proot") }.toList().takeLast(3).joinToString(" ")
                    val msg = Str.NoOutput.t(lang) + (if (detail.isNotBlank()) " $detail" else "")
                    s = s.copy(messages = s.messages + ChatMessage(id = UUID.randomUUID().toString(), role = "assistant", blocks = listOf(Block.Text(msg)), isError = true))
                    _uiError.value = UiError(ErrorKind.PROCESS, Str.StartFailed.t(lang), detail.ifBlank { "exit code $code" }, null)
                }
                putSession(s)
                sessionStore.save(s)
            }
            _busy.value = false
            setServiceActive(false)
            resetStreamState()
        }
    }

    private fun appendAssistantError(sessionId: String, text: String) {
        val cur = session(sessionId) ?: return
        val s = cur.copy(messages = cur.messages + ChatMessage(id = UUID.randomUUID().toString(), role = "assistant", blocks = listOf(Block.Text(text)), isError = true), updatedAt = System.currentTimeMillis())
        putSession(s)
        sessionStore.save(s)
        _busy.value = false
        setServiceActive(false)
    }

    // ---------------- Stop / permissions ----------------

    fun stop() {
        if (!_busy.value) return
        val b = bridge ?: return
        b.interrupt()
        if (stopWatchdog?.isActive == true) return
        stopWatchdog = scope.launch {
            delay(5000)
            if (_busy.value && bridge === b) {
                val sid = bridgeSessionId
                closeBridge(finalizeAsStopped = true)
                if (sid != null) {
                    val cur = session(sid)
                    if (cur != null) {
                        val msgs = cur.messages.map { m ->
                            if (m.blocks.any { it is Block.ToolUse && it.running }) {
                                m.copy(blocks = m.blocks.map { blk -> if (blk is Block.ToolUse && blk.running) blk.copy(running = false) else blk })
                            } else m
                        }
                        val s = cur.copy(messages = msgs + ChatMessage(id = UUID.randomUUID().toString(), role = "assistant", blocks = listOf(Block.Text(Str.Stopped.t(language.value)))), updatedAt = System.currentTimeMillis())
                        putSession(s)
                        sessionStore.save(s)
                    }
                }
                resetStreamState()
            }
        }
    }

    fun respondPermission(requestId: String, allow: Boolean, always: Boolean) {
        val list = _permissions.value
        val req = list.firstOrNull { it.requestId == requestId } ?: return
        _permissions.value = list.filterNot { it.requestId == requestId }
        val lang = language.value
        bridge?.respondPermission(
            requestId = req.requestId,
            allow = allow,
            always = always,
            inputJson = req.inputJson,
            suggestionsJson = req.suggestionsJson,
            message = if (allow) null else "The user denied this tool use. $req.toolName was not run.".takeIf { lang != com.pocketcode.app.core.AppLanguage.FA }
                ?: "کاربر اجازه استفاده از این ابزار را نداد.",
        )
    }

    /** Called when the app is opened: restart setup if it never finished. */
    fun onAppOpened() {
        val st = _runtimeStatus.value.stage
        if (st == Stage.IDLE) startSetup()
    }

    fun shutdown() {
        closeBridge(finalizeAsStopped = false)
        converter.stop()
    }

    companion object {
        @Volatile
        private var instance: Engine? = null

        fun get(context: Context): Engine =
            instance ?: synchronized(this) {
                instance ?: Engine(context.applicationContext).also { instance = it }
            }
    }
}
