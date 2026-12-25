package com.trolldroid.helper.adb

import android.content.Context
import android.util.Log
import androidx.lifecycle.Observer
import com.trolldroid.common.ipc.HelperConstants
import com.trolldroid.common.ipc.ITrollHelperService
import com.trolldroid.helper.ipc.HelperBinderHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** Discovers Android's Wireless Debugging endpoints and starts the Helper server over local ADB. */
class WirelessAdbBootstrap(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("wireless_adb", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableStatus = MutableStateFlow("Looking for Wireless Debugging")
    private val connecting = AtomicBoolean(false)
    @Volatile private var lastConnectPort: Int? = null
    @Volatile private var serverLogPath = "/data/local/tmp/trollhelper.log"
    val status: StateFlow<String> = mutableStatus.asStateFlow()
    val paired: Boolean get() = hasPairingKey()
    private var previouslyConnected = false

    init {
        scope.launch {
            HelperBinderHolder.isRunning.collect { running ->
                if (running) {
                    previouslyConnected = true
                } else if (previouslyConnected && hasPairingKey()) {
                    previouslyConnected = false
                    mutableStatus.value = "Helper server disconnected. Reconnecting."
                    kotlinx.coroutines.delay(750)
                    val port = lastConnectPort?.takeIf { it in 1..65535 }
                    if (port != null) connectAndStart(port) else connectDiscovery.start()
                }
            }
        }
    }

    private val connectDiscovery = AdbMdns(appContext, AdbMdns.TLS_CONNECT, Observer { port ->
        if (port in 1..65535) lastConnectPort = port else lastConnectPort = null
        Log.i(TAG, "TLS connect discovery reported port=$port")
        if (port in 1..65535 && hasPairingKey()) scope.launch { connectAndStart(port) }
        if (port <= 0 && !HelperBinderHolder.isRunning.value) mutableStatus.value = "Waiting for Wireless Debugging"
    })

    fun start() {
        if (hasPairingKey()) {
            mutableStatus.value = "Searching for Wireless Debugging ADB connection"
            startConnectDiscovery()
        } else {
            mutableStatus.value = "Wireless Debugging pairing required"
        }
    }

    /** Only the paired-session service searches for the TLS connect endpoint. */
    private fun startConnectDiscovery() {
        mutableStatus.value = "Searching for Wireless Debugging ADB connection"
        connectDiscovery.start()
    }

    fun stopDiscovery() {
        connectDiscovery.stop()
    }

    fun close() {
        stopDiscovery()
        scope.cancel()
    }

    fun retryConnection() {
        if (!hasPairingKey()) {
            mutableStatus.value = "Wireless Debugging pairing required"
            return
        }
        val port = lastConnectPort?.takeIf { it in 1..65535 }
        if (port != null && hasPairingKey()) {
            scope.launch { connectAndStart(port) }
        } else {
            connectDiscovery.start()
        }
    }

    private suspend fun connectAndStart(port: Int) {
        if (port !in 1..65535) {
            mutableStatus.value = "Could not bind to Helper Server Binder. Invalid ADB connect port: $port"
            return
        }
        if (!connecting.compareAndSet(false, true)) return
        var phase = "Wireless Debugging transport"
        var rediscoverAfterFailure = false
        try {
            HelperBinderHolder.refresh()
            Log.i(TAG, "Connecting Helper shell server to 127.0.0.1:$port")
            val currentServerVersion = HelperBinderHolder.binder?.let { binder ->
                runCatching { ITrollHelperService.Stub.asInterface(binder).version }.getOrNull()
            }
            val replaceOldServer = currentServerVersion == null ||
                currentServerVersion < HelperConstants.HELPER_PROTOCOL_VERSION
            if (HelperBinderHolder.isRunning.value && !replaceOldServer) {
                mutableStatus.value = "Helper server running as UID 2000"
                return
            }
            mutableStatus.value = "Connecting to Wireless Debugging"
            var launcherExited = false
            AdbClient("127.0.0.1", port, adbKey()).use { client ->
                client.connect()
                phase = "Helper shell server startup"
                mutableStatus.value = "Starting Helper shell server"
                val logPath = "/data/local/tmp/trollhelper-${System.currentTimeMillis()}.log"
                serverLogPath = logPath
                val stopOldServer = if (replaceOldServer) {
                    "old_pids=\$(pidof trolldroid-helper-server 2>/dev/null); " +
                        "if [ -n \"\$old_pids\" ]; then kill \$old_pids 2>/dev/null; fi; " +
                        "sleep 1; "
                } else ""
                // Keep discovery, preflight, and launch inside one ADB shell stream. This also
                // avoids depending on a second shell open immediately after a shell close.
                val command = "echo HELPER_PREFLIGHT; id; " +
                    // A package can have split APKs. app_process needs the base APK's dex path.
                    "apk_record=\$(pm path com.trolldroid.helper 2>&1 | sed -n '1p'); " +
                    "case \"\$apk_record\" in package:*) apk_path=\${apk_record#package:} ;; " +
                    "*) echo \"HELPER_APK_ERROR:\$apk_record\"; exit 0 ;; esac; " +
                    "echo HELPER_APK_PATH=\$apk_path; " +
                    "if [ -r \"\$apk_path\" ]; then echo APK_READABLE; " +
                    "else echo APK_NOT_READABLE; exit 0; fi; " +
                    "if [ -x /system/bin/app_process ]; then echo APP_PROCESS_EXECUTABLE; " +
                    "else echo APP_PROCESS_NOT_EXECUTABLE; exit 0; fi; " +
                    stopOldServer +
                    "(echo 'HelperServer launcher entered'; " +
                    "CLASSPATH=\"\$apk_path\" exec nohup setsid /system/bin/app_process /system/bin " +
                    "--nice-name='trolldroid-helper-server' " +
                    "com.trolldroid.helper.server.HelperServer) >${shellQuote(logPath)} 2>&1 </dev/null & " +
                    "server_pid=\$!; echo HELPER_PID=\$server_pid; " +
                    "sleep 1; if kill -0 \$server_pid 2>/dev/null; then echo HELPER_PID_ALIVE; " +
                    "else echo HELPER_PID_EXITED; fi"
                val remoteOutput = StringBuilder()
                client.shellCommand(command) {
                    remoteOutput.append(it.toString(Charsets.UTF_8))
                }
                val output = remoteOutput.toString().trim()
                val outputLines = output.lineSequence().map { it.trim() }.toSet()
                check("HELPER_PREFLIGHT" in outputLines) {
                    "ADB shell preflight returned no valid output: '$output'"
                }
                check("HELPER_APK_ERROR:" !in output) {
                    "Package Manager did not return the Helper APK path: $output"
                }
                check("APK_READABLE" in outputLines) {
                    "Helper APK is not readable by the shell process. $output"
                }
                check("APP_PROCESS_EXECUTABLE" in outputLines) {
                    "Android app_process is not executable. $output"
                }
                Log.i(TAG, "HelperServer launch response: $output")
                check("HELPER_PID=" in output) {
                    "ADB shell did not confirm HelperServer launch. Response='$output'"
                }
                launcherExited = "HELPER_PID_EXITED" in outputLines
            }
            if (launcherExited) {
                val diagnostics = runCatching { readServerDiagnostics(port) }
                    .getOrDefault("No server diagnostics available")
                error("HelperServer exited immediately after launch. $diagnostics")
            }
            repeat(48) {
                if (HelperBinderHolder.isRunning.value) {
                    mutableStatus.value = "Helper server running as UID 2000"
                    return
                }
                kotlinx.coroutines.delay(250)
            }
            val diagnostics = runCatching { readServerDiagnostics(port) }.getOrDefault("No server diagnostics available")
            mutableStatus.value = "Could not bind to Helper Server Binder. $diagnostics"
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            val message = error.message ?: error.javaClass.simpleName
            mutableStatus.value = if (phase == "Wireless Debugging transport") {
                rediscoverAfterFailure = true
                "Could not connect to Wireless Debugging. $message"
            } else {
                "Could not bind to Helper Server Binder. $message"
            }
        } finally {
            connecting.set(false)
        }
        if (rediscoverAfterFailure && hasPairingKey()) {
            // The connect port can change when Wireless Debugging restarts. Do not retry a
            // cached port after a refused connection; ask mDNS for the current endpoint again.
            lastConnectPort = null
            connectDiscovery.stop()
            kotlinx.coroutines.delay(500)
            connectDiscovery.start()
        }
    }

    private suspend fun readServerDiagnostics(port: Int): String = withContext(Dispatchers.IO) {
        val output = StringBuilder()
        AdbClient("127.0.0.1", port, adbKey()).use { client ->
            client.connect()
            val log = shellQuote(serverLogPath)
            val command = "echo '--- HelperServer diagnostics ---'; id; " +
                "echo 'Log path: $serverLogPath'; " +
                "if [ -f $log ]; then ls -l $log; tail -n 40 $log 2>&1; " +
                "else echo 'HelperServer log file was not created'; fi; " +
                "echo '--- HelperServer process ---'; " +
                "ps -A | grep -E 'trolldroid-helper-server|HelperServer' || " +
                "echo 'HelperServer process not listed'"
            client.shellCommand(command) {
                output.append(it.toString(Charsets.UTF_8))
            }
        }
        output.toString().trim().take(700).ifBlank {
            "ADB diagnostics shell returned no output for $serverLogPath. Check Wireless Debugging shell access."
        }
    }

    private fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"

    private fun hasPairingKey(): Boolean =
        preferences.getBoolean("paired", false) && !preferences.getString("adbkey", null).isNullOrBlank()

    private fun adbKey(): AdbKey = AdbKey(PreferenceAdbKeyStore(preferences), "TrollDroid Helper")

    private companion object {
        const val TAG = "WirelessAdbBootstrap"
    }
}
