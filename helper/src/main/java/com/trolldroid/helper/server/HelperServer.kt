package com.trolldroid.helper.server

import android.content.AttributionSource
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import com.trolldroid.common.ipc.HelperConstants
import java.lang.reflect.InvocationTargetException
import kotlin.system.exitProcess

object HelperServer {
    private const val USER_ID = 0 // Primary user only.
    private const val ATTEMPTS = 6
    private const val INITIAL_BACKOFF_MS = 500L
    private const val MAX_BACKOFF_MS = 2_000L
    private const val RESEND_MS = 5_000L

    private lateinit var binder: TrollHelperBinder
    private lateinit var handler: Handler

    // Strong references keep the death link alive.
    private var appToken: IBinder? = null
    private var appDeath: IBinder.DeathRecipient? = null

    @Suppress("DEPRECATION")
    @JvmStatic
    fun main(args: Array<String>) {
        val uid = Process.myUid()
        if (uid != 2000 && uid != 0) {
            System.err.println("TrollHelperServer must run as shell (2000) or root (0), not $uid")
            exitProcess(1)
        }
        if (Looper.myLooper() == null) Looper.prepareMainLooper()
        handler = Handler(Looper.getMainLooper()!!)
        binder = TrollHelperBinder()

        if (!sendWithRetry()) {
            System.err.println("TrollHelperServer: could not deliver binder, exiting")
            exitProcess(1)
        }
        println("TrollHelperServer ready (UID=$uid, version=${HelperConstants.HELPER_PROTOCOL_VERSION})")
        Looper.loop()
    }

    private fun sendWithRetry(): Boolean {
        repeat(ATTEMPTS) { attempt ->
            try {
                sendBinder()
                return true
            } catch (e: Throwable) {
                val cause = (e as? InvocationTargetException)?.targetException ?: e
                System.err.println("sendBinder attempt ${attempt + 1}/$ATTEMPTS failed: $cause")
                cause.printStackTrace()
                if (attempt < ATTEMPTS - 1) {
                    val backoff = (INITIAL_BACKOFF_MS shl attempt).coerceAtMost(MAX_BACKOFF_MS)
                    Thread.sleep(backoff)
                }
            }
        }
        return false
    }

    /** Re-delivers the binder after the helper app process dies or is updated. */
    private fun scheduleResend(delayMs: Long) {
        handler.postDelayed({
            if (!sendWithRetry()) scheduleResend(RESEND_MS)
        }, delayMs)
    }

    // Hidden APIs are reached by reflection; a plain app_process is not subject to the app blocklist.
    private fun sendBinder() {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val amBinder = serviceManager.getMethod("getService", String::class.java)
            .invoke(null, "activity") as IBinder?
            ?: error("activity service unavailable")
        val am = Class.forName("android.app.IActivityManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, amBinder) ?: error("IActivityManager unavailable")
        val amClass = Class.forName("android.app.IActivityManager")

        val authority = HelperConstants.BINDER_AUTHORITY
        val token: IBinder = Binder()
        try {
            val holder = amClass.getMethod(
                "getContentProviderExternal",
                String::class.java, Int::class.javaPrimitiveType,
                IBinder::class.java, String::class.java
            ).invoke(am, authority, USER_ID, token, authority)
                ?: error("Provider $authority not found. Is the helper app installed?")
            val provider = holder.javaClass.getField("provider").get(holder)
                ?: error("ContentProviderHolder.provider is null")
            val extras = Bundle().apply { putBinder(HelperConstants.EXTRA_BINDER, binder) }
            val reply = callProvider(provider, extras) ?: error("Provider rejected the binder")
            watchApp(reply.getBinder(HelperConstants.EXTRA_APP_TOKEN) ?: error("No app token"))
        } finally {
            // Logged rather than thrown, so it cannot hide the original failure.
            runCatching {
                amClass.getMethod(
                    "removeContentProviderExternalAsUser",
                    String::class.java, IBinder::class.java, Int::class.javaPrimitiveType
                ).invoke(am, authority, token, USER_ID)
            }.onFailure { logFailure("removeContentProviderExternalAsUser", it) }
        }
    }

    /** Tries each known IContentProvider.call shape until one succeeds. */
    private fun callProvider(provider: Any, extras: Bundle): Bundle? {
        val type = Class.forName("android.content.IContentProvider")
        val string = String::class.java
        val bundle = Bundle::class.java
        val authority = HelperConstants.BINDER_AUTHORITY
        val method = HelperConstants.METHOD_SEND_BINDER
        val uid = Process.myUid()
        val shell = if (uid == 2000) "com.android.shell" else null
        val packages = listOf(shell, null).distinct()

        val attempts = mutableListOf<Pair<String, () -> Any?>>()
        if (Build.VERSION.SDK_INT >= 31) {
            packages.forEach { pkg ->
                attempts += "AttributionSource(package=$pkg)" to {
                    val source = AttributionSource.Builder(uid).setPackageName(pkg).build()
                    type.getMethod(
                        "call", AttributionSource::class.java, string, string, string, bundle
                    ).invoke(provider, source, authority, method, null, extras)
                }
            }
        }
        packages.forEach { pkg ->
            attempts += "attributionTag call(package=$pkg)" to {
                type.getMethod("call", string, string, string, string, string, bundle)
                    .invoke(provider, pkg, null, authority, method, null, extras)
            }
            attempts += "legacy call(package=$pkg)" to {
                type.getMethod("call", string, string, string, string, bundle)
                    .invoke(provider, pkg, authority, method, null, extras)
            }
        }

        var last: Throwable? = null
        for ((name, attempt) in attempts) {
            try {
                return attempt() as Bundle?
            } catch (e: Exception) {
                logFailure(name, e)
                last = e
            }
        }
        throw IllegalStateException("Every IContentProvider.call variant failed", last)
    }

    private fun logFailure(what: String, error: Throwable) {
        val cause = (error as? InvocationTargetException)?.targetException ?: error
        System.err.println(
            "$what failed (SDK=${Build.VERSION.SDK_INT}, UID=${Process.myUid()}): $cause"
        )
    }

    private fun watchApp(token: IBinder) {
        appDeath?.let { old -> runCatching { appToken?.unlinkToDeath(old, 0) } }
        val death = IBinder.DeathRecipient { scheduleResend(1_000) }
        token.linkToDeath(death, 0)
        appToken = token
        appDeath = death
    }
}
