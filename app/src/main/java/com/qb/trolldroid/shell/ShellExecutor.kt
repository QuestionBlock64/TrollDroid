package com.qb.trolldroid.shell

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.trolldroid.common.ipc.CommandResult
import com.trolldroid.common.ipc.HelperClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

enum class ShellMode { HELPER_BINDER }

interface ShellTransport {
    val isConnected: StateFlow<Boolean>
    suspend fun connect(): Boolean
    suspend fun getUid(): Int
    suspend fun execShell(command: String): CommandResult
    suspend fun installApk(file: File): CommandResult
    suspend fun restartSystemUi(): CommandResult
    fun disconnect()
}

class HelperBinderTransport(context: Context) : ShellTransport {
    private val appContext = context.applicationContext

    override val isConnected: StateFlow<Boolean> = HelperClient.isConnected

    override suspend fun connect(): Boolean =
        withContext(Dispatchers.IO) { HelperClient.connect(appContext) }

    override suspend fun getUid(): Int =
        withContext(Dispatchers.IO) { HelperClient.getUid() }

    // HelperClient runs these on Dispatchers.IO and never retries a command it has sent.
    override suspend fun execShell(command: String): CommandResult =
        HelperClient.execShell(command)

    override suspend fun installApk(file: File): CommandResult =
        HelperClient.installApk(file)

    override suspend fun restartSystemUi(): CommandResult = HelperClient.restartSystemUi()

    override fun disconnect() = HelperClient.disconnect()
}

/** Commands run with shell privileges: never pass in text from deep links or downloads. */
class ShellExecutor(context: Context, mode: ShellMode = ShellMode.HELPER_BINDER) {
    private val transport: ShellTransport = when (mode) {
        ShellMode.HELPER_BINDER -> HelperBinderTransport(context)
    }

    val isConnected: StateFlow<Boolean> get() = transport.isConnected

    suspend fun connect(): Boolean = transport.connect()

    suspend fun getUid(): Int {
        ensureConnected()
        return transport.getUid()
    }

    /** Connects first if needed, so it also works after disconnect(). */
    suspend fun execShell(command: String): CommandResult {
        ensureConnected()
        return transport.execShell(command)
    }

    suspend fun installApk(file: File): CommandResult {
        ensureConnected()
        return transport.installApk(file)
    }

    suspend fun restartSystemUi(): CommandResult {
        ensureConnected()
        return transport.restartSystemUi()
    }

    fun disconnect() = transport.disconnect()

    private suspend fun ensureConnected() {
        if (!isConnected.value) transport.connect()
    }
}

/** Connects when first shown and recomposes as the connection changes. */
@Composable
fun rememberHelperConnected(executor: ShellExecutor): Boolean {
    LaunchedEffect(executor) { executor.connect() }
    val connected by executor.isConnected.collectAsState()
    return connected
}
