package com.trolldroid.helper.ipc

import android.os.IBinder
import android.os.RemoteException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object HelperBinderHolder {
    /** Binder and recipient change together, so they can never be mismatched. */
    private class Link(val binder: IBinder) : IBinder.DeathRecipient {
        override fun binderDied() = remove(this)

        fun unlink() {
            runCatching { binder.unlinkToDeath(this, 0) }
        }
    }

    private val lock = Any()
    private val running = MutableStateFlow(false)
    private val changes = MutableStateFlow(0)
    val isRunning: StateFlow<Boolean> = running.asStateFlow()

    /** Changes on every new binder, including a replacement while already running. */
    val generation: StateFlow<Int> = changes.asStateFlow()

    @Volatile
    private var link: Link? = null

    val binder: IBinder? get() = link?.binder

    fun set(newBinder: IBinder): Boolean {
        synchronized(lock) {
            val next = Link(newBinder)
            try {
                newBinder.linkToDeath(next, 0)
            } catch (e: RemoteException) {
                return false // Already dead: keep whatever we had.
            }
            link?.unlink()
            link = next
            running.value = true
            changes.value++
            return true
        }
    }

    /** Blocking IPC: keep off the main thread. */
    fun refresh() {
        val current = link ?: return
        if (!current.binder.pingBinder()) remove(current)
    }

    private fun remove(dead: Link) {
        synchronized(lock) {
            if (link !== dead) return
            dead.unlink()
            link = null
            running.value = false
        }
    }
}
