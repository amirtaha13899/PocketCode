package com.pocketcode.app.runtime

import android.content.Context
import java.io.File

/**
 * Describes the on-device Linux runtime.
 *
 * Android 10+ forbids execve() of files in app-private storage, so the proot
 * executable, its ELF loader and its shared libraries are shipped inside the
 * APK as native libraries. They are extracted to applicationInfo.nativeLibraryDir,
 * which is the one app-owned directory where execution is allowed.
 */
class ProotRuntime(private val context: Context) {

    val nativeDir: String = context.applicationInfo.nativeLibraryDir
    val filesDir: File = context.filesDir
    val rootfs: File = File(filesDir, "rootfs")
    val tmpDir: File = File(filesDir, "proot-tmp")
    val downloadsDir: File = File(filesDir, "downloads")

    val prootBin: File = File(nativeDir, "libproot.so")
    val loaderBin: File = File(nativeDir, "libproot-loader.so")
    val tallocLib: File = File(nativeDir, "libtalloc.so")
    val shmemLib: File = File(nativeDir, "libandroid-shmem.so")

    fun nativeLibsPresent(): Boolean =
        listOf(prootBin, loaderBin, tallocLib, shmemLib).all { it.isFile && it.length() > 0 }

    fun prepareDirs() {
        tmpDir.mkdirs()
        downloadsDir.mkdirs()
    }

    fun baseEnv(): Map<String, String> = linkedMapOf(
        "HOME" to "/root",
        "USER" to "root",
        "LOGNAME" to "root",
        "SHELL" to "/bin/bash",
        "TERM" to "xterm-256color",
        "PATH" to "/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "LANG" to "C.UTF-8",
        "LC_ALL" to "C.UTF-8",
        "TMPDIR" to "/tmp",
        "PROOT_TMP_DIR" to tmpDir.absolutePath,
        "PROOT_LOADER" to loaderBin.absolutePath,
        "PROOT_NO_SECCOMP" to "1",
        "LD_LIBRARY_PATH" to "${filesDir.absolutePath}:$nativeDir",
    )

    /** Full argv for proot: proot options + the guest program and its arguments. */
    fun prootCommand(guestArgs: List<String>): List<String> {
        val a = ArrayList<String>(guestArgs.size + 20)
        a += prootBin.absolutePath
        a += "--kill-on-exit"
        a += "-0"
        a += "--link2symlink"
        a += "--rootfs=${rootfs.absolutePath}"
        a += "-w"
        a += "/root"
        a += "-b"
        a += "/dev"
        a += "-b"
        a += "/proc"
        a += "-b"
        a += "/sys"
        a += "-b"
        a += "${tmpDir.absolutePath}:/tmp"
        a += "-b"
        a += "${tmpDir.absolutePath}:/dev/shm"
        a += guestArgs
        return a
    }
}
