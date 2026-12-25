package com.trolldroid.helper.server

import android.system.Os
import android.system.OsConstants
import android.os.ParcelFileDescriptor
import com.trolldroid.common.ipc.CommandResult
import com.trolldroid.common.ipc.HelperConstants
import com.trolldroid.common.ipc.ITrollHelperService
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class TrollHelperBinder : ITrollHelperService.Stub() {

    // Leaves Binder threads free for pings and status calls while commands run.
    private val slots = Semaphore(MAX_CONCURRENT)

    override fun getUid(): Int = Os.getuid()

    override fun getVersion(): Int = HelperConstants.HELPER_PROTOCOL_VERSION

    override fun isAlive(): Boolean = true

    override fun execShell(command: String): CommandResult {
        if (!slots.tryAcquire()) {
            return CommandResult(75, "", "Helper busy: $MAX_CONCURRENT commands already running")
        }
        return try {
            run(command)
        } finally {
            slots.release()
        }
    }

    override fun installApk(apk: ParcelFileDescriptor, size: Long): CommandResult {
        val uid = getUid()
        if (uid != 2000) {
            runCatching { apk.close() }
            return CommandResult(1, "", "APK installation requires shell UID 2000; Helper server is running as UID $uid")
        }
        if (size <= 0L) {
            runCatching { apk.close() }
            return CommandResult(1, "", "APK size must be greater than zero")
        }
        if (!slots.tryAcquire()) {
            runCatching { apk.close() }
            return CommandResult(75, "", "Helper busy: $MAX_CONCURRENT commands already running")
        }
        return try {
            installFromShellFile(apk, size)
        } finally {
            slots.release()
        }
    }

    /** Streams to a shell-owned temp file, then asks the shell package command to install it. */
    private fun installFromShellFile(apk: ParcelFileDescriptor, size: Long): CommandResult {
        val remotePath = "/data/local/tmp/trolldroid-${UUID.randomUUID()}.apk"
        val staged = run(
            "cat > $remotePath",
            ParcelFileDescriptor.AutoCloseInputStream(apk),
            size,
            INSTALL_TIMEOUT_SECONDS
        )
        if (!staged.isSuccess) {
            val cleanup = run("rm -f $remotePath")
            return CommandResult(
                staged.exitCode,
                staged.stdout,
                listOf(
                    "Could not stage APK for shell installation.",
                    staged.stderr,
                    if (cleanup.isSuccess) "" else "Temporary APK cleanup failed: ${cleanup.stderr.ifBlank { cleanup.stdout }}"
                ).filter(String::isNotBlank).joinToString("\n")
            )
        }

        val install = run(
            "pm install -r -d --user current $remotePath",
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS
        )
        val cleanup = run("rm -f $remotePath")
        return CommandResult(
            install.exitCode,
            listOf(staged.stdout, install.stdout).filter(String::isNotBlank).joinToString("\n"),
            listOf(
                install.stderr,
                if (cleanup.isSuccess) "" else "Temporary APK cleanup failed: ${cleanup.stderr.ifBlank { cleanup.stdout }}"
            ).filter(String::isNotBlank).joinToString("\n")
        )
    }

    override fun restartSystemUi(): CommandResult = execShell("am crash com.android.systemui")

    private fun run(
        command: String,
        input: InputStream? = null,
        expectedInputBytes: Long? = null,
        timeoutSeconds: Long = TIMEOUT_SECONDS
    ): CommandResult {
        var process: Process? = null
        var collectors = emptyList<StreamCollector>()
        var finished = false
        var grouped = false
        var streamFailure: Exception? = null
        return try {
            val (started, ownGroup) = start(command)
            process = started
            grouped = ownGroup
            val out = StreamCollector(started.inputStream)
            val err = StreamCollector(started.errorStream)
            collectors = listOf(out, err)

            if (input == null) {
                started.outputStream.close()
            } else {
                try {
                    input.use { source ->
                        started.outputStream.use { destination ->
                            val copied = source.copyTo(destination, bufferSize = 64 * 1024)
                            if (expectedInputBytes != null && copied != expectedInputBytes) {
                                throw IOException("APK stream size changed: expected $expectedInputBytes bytes, sent $copied")
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is InterruptedException) throw e
                    streamFailure = e
                    // The command may have rejected the session before consuming stdin. Close
                    // the pipe, wait for its response, and preserve Package Manager diagnostics.
                    runCatching { started.outputStream.close() }
                }
            }

            finished = started.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                killTree(started, grouped)
                started.waitFor(2, TimeUnit.SECONDS)
            }

            val stdout = out.await()
            val processStderr = err.await()
            val stderr = listOf(
                processStderr,
                streamFailure?.let { "APK stream write failed: $it" }.orEmpty()
            ).filter(String::isNotBlank).joinToString("\n")
            if (finished && streamFailure == null) {
                CommandResult(started.exitValue(), stdout, stderr)
            } else {
                val exitCode = if (!finished) 124 else started.exitValue().takeIf { it != 0 } ?: -1
                val timeout = if (finished) "" else "Timed out after ${timeoutSeconds}s"
                CommandResult(exitCode, stdout, listOf(stderr, timeout).filter(String::isNotBlank).joinToString("\n"))
            }
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            CommandResult(-1, "", "command failed: $e")
        } finally {
            runCatching { input?.close() }
            if (!finished) process?.let { killTree(it, grouped) }
            process?.destroy()
            collectors.forEach { it.close() }
        }
    }

    /** Returns the process and whether it leads its own process group. */
    private fun start(command: String): Pair<Process, Boolean> = try {
        // setsid gives the command its own process group, so a timeout can kill its children.
        ProcessBuilder("setsid", "sh", "-c", command).start() to true
    } catch (e: IOException) {
        System.err.println("setsid unavailable, using plain sh (children may survive a timeout): $e")
        ProcessBuilder("sh", "-c", command).start() to false
    }

    private fun killTree(process: Process, grouped: Boolean) {
        if (!process.isAlive) return
        if (!grouped) {
            process.destroyForcibly()
            return
        }
        // Android has no public Process.pid(); read the field (allowed under app_process).
        runCatching {
            val field = process.javaClass.getDeclaredField("pid").apply { isAccessible = true }
            val pid = field.getInt(process)
            if (pid > 1) Os.kill(-pid, OsConstants.SIGKILL)
        }.onFailure { System.err.println("Could not kill process group: $it") }
        process.destroyForcibly()
    }

    /** Drains a pipe fully but keeps only what fits safely in a Binder transaction. */
    private class StreamCollector(private val stream: InputStream) {
        private val text = StringBuilder()
        private var truncated = false

        private val worker = thread(isDaemon = true) {
            runCatching {
                val reader = stream.reader()
                val buffer = CharArray(4096)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    synchronized(text) {
                        val room = MAX_CHARS - text.length
                        if (room > 0) text.append(buffer, 0, minOf(read, room))
                        if (read > room) truncated = true
                    }
                }
            }
        }

        fun await(): String {
            // A background child can hold the pipe open after sh exits.
            worker.join(2_000)
            if (worker.isAlive) {
                close()
                worker.join(1_000)
            }
            return synchronized(text) {
                if (truncated) "$text\n[output truncated]" else text.toString()
            }
        }

        /** Closes the raw pipe to unblock a pending read. */
        fun close() {
            runCatching { stream.close() }
        }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 30L
        const val INSTALL_TIMEOUT_SECONDS = 300L
        const val MAX_CONCURRENT = 4
        const val MAX_CHARS = 64 * 1024
    }
}
