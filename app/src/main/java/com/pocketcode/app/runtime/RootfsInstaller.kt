package com.pocketcode.app.runtime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Downloads the Ubuntu base root filesystem with resume support, verifies its
 * SHA-256 and extracts it while preserving permissions, symlinks and hard links.
 *
 * Binaries inside the rootfs are never executed directly by Android: proot's
 * loader maps them in the guest, so missing exec bits on app-private storage
 * do not block execution. Modes are still restored for tools like dpkg.
 */
class RootfsInstaller(private val context: Context, private val runtime: ProotRuntime) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val partFile: File get() = File(runtime.downloadsDir, "ubuntu-base.tar.gz.part")

    suspend fun download(onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        runtime.prepareDirs()
        val part = partFile
        var existing = if (part.exists()) part.length() else 0L
        if (existing > SPEC_SIZE) {
            part.delete()
            existing = 0L
        }
        val builder = Request.Builder().url(SPEC_URL).header("User-Agent", "PocketCode/1.0")
        if (existing > 0) builder.header("Range", "bytes=$existing-")
        client.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 416) {
                // Already complete.
                return@withContext part
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} ${resp.message}")
            val body = resp.body ?: throw IOException("Empty response")
            val append = resp.code == 206 && existing > 0
            if (!append) existing = 0L
            val total = SPEC_SIZE
            var written = existing
            onProgress(written, total)
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        onProgress(written, total)
                    }
                    out.flush()
                }
            }
        }
        if (part.length() != SPEC_SIZE) throw IOException("Incomplete download: ${part.length()} of $SPEC_SIZE bytes")
        part
    }

    suspend fun verify(file: File): String = withContext(Dispatchers.IO) {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun extract(archive: File, onProgress: (Float) -> Unit): Unit = withContext(Dispatchers.IO) {
        val root = runtime.rootfs
        if (root.exists()) root.deleteRecursively()
        root.mkdirs()
        val rootPath = root.canonicalFile.toPath()
        val expected = (SPEC_SIZE * 3.7).toLong() // uncompressed size is roughly 3.7x
        var extractedBytes = 0L
        var lastProgress = -1

        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive)), true)).use { tar ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = tar.nextEntry ?: break
                val rawName = entry.name.trimStart('/').removePrefix("./")
                if (rawName.isEmpty()) continue
                val target = rootPath.resolve(rawName).normalize()
                if (!target.startsWith(rootPath)) continue
                val outFile = target.toFile()

                when {
                    entry.isDirectory -> {
                        outFile.mkdirs()
                    }
                    entry.isSymbolicLink -> {
                        outFile.parentFile?.mkdirs()
                        if (outFile.exists() || Files.isSymbolicLink(target)) outFile.delete()
                        try {
                            Files.createSymbolicLink(target, Paths.get(entry.linkName))
                        } catch (_: Throwable) {
                            // Symbolic links are best effort on unusual file systems.
                        }
                    }
                    entry.isLink -> {
                        outFile.parentFile?.mkdirs()
                        if (outFile.exists()) outFile.delete()
                        val linkTarget = rootPath.resolve(entry.linkName.trimStart('/').removePrefix("./")).normalize()
                        if (linkTarget.startsWith(rootPath)) {
                            val src = linkTarget.toFile()
                            if (src.isFile && src.length() == entry.size) {
                                try {
                                    Files.createLink(target, linkTarget)
                                } catch (_: Throwable) {
                                    runCatching { src.inputStream().use { i -> outFile.outputStream().use { o -> i.copyTo(o) } } }
                                }
                            } else {
                                runCatching { src.inputStream().use { i -> outFile.outputStream().use { o -> i.copyTo(o) } } }
                            }
                        }
                    }
                    entry.isFile -> {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { out -> tar.copyTo(out, 64 * 1024) }
                        val mode = entry.mode
                        val exec = (mode and 0b001_001_001) != 0
                        outFile.setReadable(true, false)
                        outFile.setWritable(true, true)
                        outFile.setExecutable(exec, false)
                    }
                }
                extractedBytes += entry.size.coerceAtLeast(0)
                val p = (extractedBytes.toFloat() / expected).coerceIn(0f, 1f)
                val pct = (p * 100).toInt()
                if (pct != lastProgress) {
                    lastProgress = pct
                    onProgress(p)
                }
            }
        }
        // Make sure archive directories are traversable.
        root.walkTopDown().forEach { f -> if (f.isDirectory) f.setExecutable(true, false) }
        onProgress(1f)
    }

    /** DNS and hosts files that Android apps can use inside the guest. */
    suspend fun configureGuest(exec: suspend (String) -> Int) {
        withContext(Dispatchers.IO) {
            val etc = File(runtime.rootfs, "etc").apply { mkdirs() }
            File(etc, "resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 9.9.9.9\n")
            File(etc, "hosts").writeText("127.0.0.1 localhost\n::1 localhost ip6-localhost\n")
        }
        exec("mkdir -p /root/workspace/uploads /root/.claude")
    }

    companion object {
        const val SPEC_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"
        const val SPEC_SHA256 = "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"
        const val SPEC_SIZE = 29_936_675L
    }
}
