package com.qb.trolldroid

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.qb.trolldroid.shell.ShellExecutor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface PmsdInstallState {
    data object Checking : PmsdInstallState
    data object NeedsSamsungAutoBlockerAck : PmsdInstallState
    data object Ready : PmsdInstallState
    data object Success : PmsdInstallState
    data class Installing(val step: String) : PmsdInstallState
    data class Failed(val reason: PmsdError) : PmsdInstallState
}

enum class PmsdError { TransportUnavailable, PolicyBlocked, IoError, Unknown }

/** Initializes the in-process pmsd signer identity once and repairs it only when its health check fails. */
class PmsdInstallManager(
    private val dataStore: DataStore<Preferences>,
    private val shellExecutor: ShellExecutor,
    private val signer: PmsdSigner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isSamsung: Boolean = SamsungPreFlightHelper.requiresAutoBlockerWarning()
) {
    private val mutableState = MutableStateFlow<PmsdInstallState>(PmsdInstallState.Checking)
    val state: StateFlow<PmsdInstallState> = mutableState.asStateFlow()

    suspend fun initializeIfNeeded(samsungAutoBlockerAcknowledged: Boolean = false) = withContext(ioDispatcher) {
        mutableState.value = PmsdInstallState.Checking
        try {
            val preferences = dataStore.data.first()
            val markedInstalled = preferences[INSTALLED] == true
            val storedVersion = preferences[VERSION] ?: 0
            val identityHealthy = signer.isHealthy()
            if (identityHealthy) {
                if (!markedInstalled || storedVersion != PmsdSigner.VERSION) {
                    dataStore.edit {
                        it[INSTALLED] = true
                        it[VERSION] = PmsdSigner.VERSION
                    }
                }
                mutableState.value = if (markedInstalled && storedVersion == PmsdSigner.VERSION) {
                    PmsdInstallState.Ready
                } else {
                    PmsdInstallState.Success
                }
                return@withContext
            }

            if (isSamsung && !samsungAutoBlockerAcknowledged) {
                mutableState.value = PmsdInstallState.NeedsSamsungAutoBlockerAck
                return@withContext
            }

            mutableState.value = PmsdInstallState.Installing("Connecting to Persistence Helper")
            if (!shellExecutor.connect()) {
                mutableState.value = PmsdInstallState.Failed(PmsdError.TransportUnavailable)
                return@withContext
            }
            val transportCheck = shellExecutor.execShell("id -u")
            if (!transportCheck.isSuccess || transportCheck.stdout.trim() != "2000") {
                mutableState.value = PmsdInstallState.Failed(
                    if (transportCheck.stderr.contains("denied", ignoreCase = true)) {
                        PmsdError.PolicyBlocked
                    } else {
                        PmsdError.TransportUnavailable
                    }
                )
                return@withContext
            }

            mutableState.value = PmsdInstallState.Installing("Initializing signing identity")
            signer.initialize()
            check(signer.isHealthy()) { "Signer health check failed" }
            dataStore.edit {
                it[INSTALLED] = true
                it[VERSION] = PmsdSigner.VERSION
            }
            mutableState.value = PmsdInstallState.Success
        } catch (_: SecurityException) {
            mutableState.value = PmsdInstallState.Failed(PmsdError.PolicyBlocked)
        } catch (_: java.io.IOException) {
            mutableState.value = PmsdInstallState.Failed(PmsdError.IoError)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            mutableState.value = PmsdInstallState.Failed(PmsdError.Unknown)
        }
    }

    private companion object {
        val INSTALLED = booleanPreferencesKey("pmsd_installed")
        val VERSION = intPreferencesKey("pmsd_version")
    }
}
