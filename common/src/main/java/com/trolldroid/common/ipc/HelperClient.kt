package com.trolldroid.common.ipc

import android.content.Context
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

object HelperClient {
    private const val TAG = "HelperClient"

    private class Session(val binder: IBinder) : IBinder.DeathRecipient {
        val service: ITrollHelperService = ITrollHelperService.Stub.asInterface(binder)
        override fun binderDied() = drop(this)
    }

    private val lock = Any()
    private val connected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = connected.asStateFlow()

    @Volatile private var session: Session? = null
    @Volatile private var appContext: Context? = null
    private var epoch = 0 // Bumped by disconnect() to cancel an in-flight connect().

    /** Blocking IPC (may cold-start the helper app): call from a background thread. */
    fun connect(context: Context): Boolean {
        val app = context.applicationContext
        val startEpoch = synchronized(lock) {
            appContext = app
            epoch
        }
        val existing = session
        if (existing?.binder?.isBinderAlive == true) {
            val version = runCatching { existing.service.version }.getOrDefault(-1)
            if (version >= HelperConstants.HELPER_PROTOCOL_VERSION) return true
            drop(existing)
        }

        return try {
            // No lock held here, so disconnect() and death callbacks never wait on IPC.
            val remote = app.contentResolver.call(
                Uri.parse("content://${HelperConstants.BINDER_AUTHORITY}"),
                HelperConstants.METHOD_GET_BINDER, null, null
            )?.getBinder(HelperConstants.EXTRA_BINDER)
            if (remote == null || !remote.pingBinder()) {
                session?.takeIf { !it.binder.isBinderAlive }?.let { drop(it) }
                false
            } else {
                val protocolVersion = ITrollHelperService.Stub.asInterface(remote).version
                if (protocolVersion < HelperConstants.HELPER_PROTOCOL_VERSION) {
                    Log.w(
                        TAG,
                        "Helper protocol $protocolVersion is older than required ${HelperConstants.HELPER_PROTOCOL_VERSION}"
                    )
                    false
                } else {
                    publish(remote, startEpoch)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "connect failed", e)
            false
        }
    }

    private fun publish(remote: IBinder, startEpoch: Int): Boolean {
        synchronized(lock) {
            if (epoch != startEpoch) return false
            if (session?.binder?.isBinderAlive == true) return true
            val next = Session(remote)
            remote.linkToDeath(next, 0) // Throws if already dead.
            session?.let { unlink(it) }
            session = next
            connected.value = true
            return true
        }
    }

    fun disconnect() {
        synchronized(lock) {
            epoch++
            appContext = null
            session?.let { drop(it) }
        }
    }

    /** Clears only the given session, so a late failure cannot remove a newer one. */
    private fun drop(dead: Session) {
        synchronized(lock) {
            if (session !== dead) return
            unlink(dead)
            session = null
            connected.value = false
        }
    }

    private fun unlink(old: Session) {
        runCatching { old.binder.unlinkToDeath(old, 0) }
    }

    suspend fun execShell(command: String): CommandResult = call { it.execShell(command) }

    /** Streams an APK file descriptor to Helper; APK bytes never cross Binder as a large parcel. */
    suspend fun installApk(file: File): CommandResult = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) {
            return@withContext CommandResult(1, "", "APK file is missing or empty")
        }
        if (session?.binder?.isBinderAlive != true) appContext?.let { connect(it) }
        val current = session
            ?: return@withContext CommandResult(-1, "", "Helper is not connected")
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                current.service.installApk(descriptor, file.length())
            }
        } catch (e: Exception) {
            handleFailure(current, e)
            CommandResult(-1, "", "Helper APK install IPC failed: $e")
        }
    }

    suspend fun restartSystemUi(): CommandResult = call { it.restartSystemUi() }

    /** Blocking IPC. Returns -1 when disconnected. */
    fun getUid(): Int = query { it.uid }

    /** Blocking IPC. Returns -1 when disconnected. */
    fun getVersion(): Int = query { it.version }

    private fun query(block: (ITrollHelperService) -> Int): Int {
        val current = session ?: return -1
        return try {
            block(current.service)
        } catch (e: Exception) {
            handleFailure(current, e)
            -1
        }
    }

    private fun handleFailure(used: Session, error: Exception) {
        // An oversized transaction does not mean the server is gone.
        val broken = error is RemoteException && error !is TransactionTooLargeException
        if (broken || !used.binder.isBinderAlive) drop(used)
    }

    private suspend fun call(block: (ITrollHelperService) -> CommandResult): CommandResult =
        withContext(Dispatchers.IO) {
            // Reconnect before sending. A sent command is never retried, as it may have run.
            if (session?.binder?.isBinderAlive != true) appContext?.let { connect(it) }
            val current = session
                ?: return@withContext CommandResult(-1, "", "Helper is not connected")
            try {
                block(current.service)
            } catch (e: Exception) {
                handleFailure(current, e)
                CommandResult(-1, "", "Helper IPC failed: $e")
            }
        }
}
