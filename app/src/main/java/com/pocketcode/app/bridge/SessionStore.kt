package com.pocketcode.app.bridge

import android.content.Context
import com.pocketcode.app.core.ChatSession
import com.pocketcode.app.core.toChatSession
import com.pocketcode.app.core.toJson
import org.json.JSONObject
import java.io.File

/** Persists chat sessions as JSON files. The Claude Code transcript itself stays in the guest's ~/.claude. */
class SessionStore(context: Context) {

    private val dir: File = File(context.filesDir, "sessions").apply { mkdirs() }

    fun loadAll(): List<ChatSession> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching { JSONObject(f.readText()).toChatSession() }.getOrNull()
        }.sortedByDescending { it.updatedAt }
    }

    fun save(session: ChatSession) {
        runCatching { File(dir, "${session.id}.json").writeText(session.toJson().toString()) }
    }

    fun delete(id: String) {
        runCatching { File(dir, "$id.json").delete() }
    }
}
