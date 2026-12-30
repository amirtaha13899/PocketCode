package com.pocketcode.app.runtime

import android.content.Context
import android.os.Build
import android.os.StatFs
import com.pocketcode.app.core.AppError
import com.pocketcode.app.core.ErrorKind
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.Stage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.File
import java.io.IOException

class SetupException(val error: AppError) : Exception(error.detail)

class RuntimeManager(private val context: Context, val runtime: ProotRuntime) {

    data class ExecResult(val exit: Int, val stdout: String, val stderr: String) {
        val ok: Boolean get() = exit == 0
        fun combined(): String = (stdout + "\n" + stderr).trim()
    }

    private val installer = RootfsInstaller(context, runtime)
    private val stampFile = File(runtime.filesDir, "rootfs.stamp")
    private val bootstrapStamp = File(runtime.filesDir, "bootstrap.stamp")

    private fun statfsFreeBytes(): Long = try {
        val sf = StatFs(runtime.filesDir.absolutePath)
        sf.availableBytes
    } catch (_: Throwable) {
        Long.MAX_VALUE
    }

    suspend fun exec(
        script: String,
        extraEnv: Map<String, String> = emptyMap(),
        timeoutMs: Long = 15 * 60_000L,
        onLine: ((String) -> Unit)? = null,
    ): ExecResult = withContext(Dispatchers.IO) {
        val env = runtime.baseEnv() + extraEnv
        val cmd = runtime.prootCommand(listOf("/bin/bash", "-c", script))
        val pb = ProcessBuilder(cmd)
        pb.directory(runtime.filesDir)
        pb.environment().clear()
        pb.environment().putAll(env)
        val process: Process = try {
            pb.start()
        } catch (e: IOException) {
            return@withContext ExecResult(-1, "", e.message ?: "Cannot start runtime")
        }
        val outBuf = StringBuilder()
        val errBuf = StringBuilder()
        try {
            coroutineScope {
                val outJob = async(Dispatchers.IO) {
                    try {
                        process.inputStream.bufferedReader().use { r: BufferedReader ->
                            while (true) {
                                val line = r.readLine() ?: break
                                outBuf.append(line).append('\n')
                                try { onLine?.invoke(line) } catch (_: Throwable) {}
                            }
                        }
                    } catch (_: Throwable) {}
                }
                val errJob = async(Dispatchers.IO) {
                    try {
                        process.errorStream.bufferedReader().use { r: BufferedReader ->
                            while (true) {
                                val line = r.readLine() ?: break
                                errBuf.append(line).append('\n')
                                try { onLine?.invoke(line) } catch (_: Throwable) {}
                            }
                        }
                    } catch (_: Throwable) {}
                }
                val finished = withTimeoutOrNull(timeoutMs) { process.waitFor() }
                if (finished == null) {
                    process.destroyForcibly()
                }
                outJob.join()
                errJob.join()
            }
            ExecResult(if (process.isAlive) -2 else process.exitValue(), outBuf.toString(), errBuf.toString())
        } catch (c: CancellationException) {
            process.destroyForcibly()
            throw c
        } catch (e: Throwable) {
            process.destroyForcibly()
            ExecResult(-1, outBuf.toString(), (errBuf.toString() + "\n" + (e.message ?: "")).trim())
        }
    }

    private suspend fun guestFileExists(path: String): Boolean {
        val r = exec("test -e '$path' && echo yes || echo no", timeoutMs = 30_000)
        return r.stdout.contains("yes")
    }

    private suspend fun claudeInstalled(): Boolean = guestFileExists("/root/.local/bin/claude")

    private fun rootfsReady(): Boolean =
        stampFile.exists() && stampFile.readText().trim() == RootfsInstaller.SPEC_SHA256 && File(runtime.rootfs, "usr/bin/bash").isFile

    /**
     * Idempotent full setup. Calls [emit] with progress. Throws [SetupException] on failure.
     * [reinstallClaude] forces a reinstall, [redownload] discards the rootfs and starts over.
     */
    suspend fun ensureInstalled(
        reinstallClaude: Boolean = false,
        redownload: Boolean = false,
        emit: (com.pocketcode.app.core.RuntimeStatus) -> Unit,
    ) {
        emit(com.pocketcode.app.core.RuntimeStatus(Stage.CHECKING, 0f, null, null, null))

        if (!Build.SUPPORTED_ABIS.contains("arm64-v8a") || Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" }) {
            throw SetupException(AppError(ErrorKind.UNSUPPORTED_DEVICE, "ABIs: ${Build.SUPPORTED_ABIS.joinToString()}", null))
        }
        if (!runtime.nativeLibsPresent()) {
            throw SetupException(AppError(ErrorKind.UNSUPPORTED_DEVICE, "Native runtime libraries are missing from the APK.", null))
        }
        runtime.prepareDirs()

        // 1. Root filesystem
        val needRootfs = redownload || !rootfsReady()
        if (needRootfs) {
            if (redownload) {
                stampFile.delete()
                runtime.rootfs.deleteRecursively()
            }
            val free = statfsFreeBytes()
            if (free < 600L * 1024 * 1024) {
                throw SetupException(AppError(ErrorKind.STORAGE, "Free space: ${free / (1024 * 1024)} MB", FixAction.RETRY))
            }
            val archive: File
            try {
                archive = installer.download { done, total ->
                    emit(com.pocketcode.app.core.RuntimeStatus(Stage.ROOTFS_DOWNLOAD, (done.toFloat() / total).coerceIn(0f, 1f), "$done/$total"))
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                throw SetupException(AppError(ErrorKind.NETWORK, e.message ?: "Download failed", FixAction.RETRY))
            }

            emit(com.pocketcode.app.core.RuntimeStatus(Stage.ROOTFS_VERIFY, 0f, null))
            val digest = try {
                installer.verify(archive)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                throw SetupException(AppError(ErrorKind.CHECKSUM, e.message ?: "Cannot read download", FixAction.REDOWNLOAD))
            }
            if (!digest.equals(RootfsInstaller.SPEC_SHA256, ignoreCase = true)) {
                archive.delete()
                throw SetupException(AppError(ErrorKind.CHECKSUM, "SHA-256 mismatch: $digest", FixAction.REDOWNLOAD))
            }

            emit(com.pocketcode.app.core.RuntimeStatus(Stage.ROOTFS_EXTRACT, 0f, null))
            try {
                installer.extract(archive) { p ->
                    emit(com.pocketcode.app.core.RuntimeStatus(Stage.ROOTFS_EXTRACT, p, null))
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                throw SetupException(AppError(ErrorKind.EXTRACTION, e.message ?: "Extraction failed", FixAction.REDOWNLOAD))
            }
            installer.configureGuest { script -> exec(script, timeoutMs = 60_000).exit }
            archive.delete()
            stampFile.writeText(RootfsInstaller.SPEC_SHA256)
            bootstrapStamp.delete()
        }

        // 2. Base packages (curl, ca-certificates, git) needed by the Claude installer and by Claude itself.
        if (!bootstrapStamp.exists()) {
            emit(com.pocketcode.app.core.RuntimeStatus(Stage.BOOTSTRAP, 0f, null))
            val script = """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                apt-get -o APT::Sandbox::User=root update
                apt-get -o APT::Sandbox::User=root install -y --no-install-recommends curl ca-certificates git
                apt-get clean
                rm -rf /var/lib/apt/lists/*
                echo BOOTSTRAP_OK
            """.trimIndent()
            val res = exec(script, timeoutMs = 12 * 60_000L)
            if (!res.ok || !res.stdout.contains("BOOTSTRAP_OK")) {
                throw SetupException(AppError(ErrorKind.BOOTSTRAP, tail(res.combined()), FixAction.RETRY))
            }
            bootstrapStamp.writeText("ok")
        }

        // 3. Claude Code via the official installer, inside the guest.
        var installed = claudeInstalled()
        if (reinstallClaude && installed) {
            exec("rm -f /root/.local/bin/claude && rm -rf /root/.local/share/claude /root/.claude/downloads", timeoutMs = 60_000)
            installed = false
        }
        if (!installed) {
            emit(com.pocketcode.app.core.RuntimeStatus(Stage.CLAUDE_INSTALL, 0f, null))
            val script = """
                set -e
                export HOME=/root
                cd /root
                curl -fsSL --retry 3 -o /tmp/claude-install.sh https://claude.ai/install.sh
                bash /tmp/claude-install.sh
                rm -f /tmp/claude-install.sh
                echo INSTALL_OK
            """.trimIndent()
            val res = exec(script, timeoutMs = 15 * 60_000L)
            if (!res.ok || !res.stdout.contains("INSTALL_OK")) {
                throw SetupException(AppError(ErrorKind.CLAUDE_INSTALL, tail(res.combined()), FixAction.REINSTALL_CLAUDE))
            }
        }

        // 4. Verify `claude --version` inside the guest.
        emit(com.pocketcode.app.core.RuntimeStatus(Stage.CLI_VERIFY, 0f, null))
        val ver = exec("export HOME=/root; /root/.local/bin/claude --version", timeoutMs = 90_000)
        val versionLine = (ver.stdout + "\n" + ver.stderr).lineSequence().map { it.trim() }.firstOrNull { it.contains("Claude Code") || Regex("^\\d+\\.\\d+").containsMatchIn(it) }
        if (!ver.ok || versionLine.isNullOrBlank()) {
            val kind = if (!claudeInstalled()) ErrorKind.CLAUDE_NOT_FOUND else ErrorKind.CLAUDE_INSTALL
            throw SetupException(AppError(kind, tail(ver.combined()), FixAction.REINSTALL_CLAUDE))
        }
        emit(com.pocketcode.app.core.RuntimeStatus(Stage.READY, 1f, null, versionLine, null))
    }

    private fun tail(text: String, max: Int = 700): String = if (text.length <= max) text else text.takeLast(max)
}
