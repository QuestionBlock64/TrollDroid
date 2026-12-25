package com.trolldroid.helper.ipc

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.trolldroid.common.ipc.HelperConstants

class BinderProvider : ContentProvider() {

    private val appToken = Binder()

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        return when (method) {
            HelperConstants.METHOD_SEND_BINDER -> {
                if (uid != 2000 && uid != 0) {
                    throw SecurityException("sendBinder denied for UID $uid")
                }
                val binder = extras?.getBinder(HelperConstants.EXTRA_BINDER) ?: return null
                if (!HelperBinderHolder.set(binder)) return null
                Bundle().apply { putBinder(HelperConstants.EXTRA_APP_TOKEN, appToken) }
            }

            HelperConstants.METHOD_GET_BINDER -> {
                enforceClient(uid)
                // isBinderAlive is local; a ping here could hang on a busy server.
                val binder = HelperBinderHolder.binder?.takeIf { it.isBinderAlive }
                Bundle().apply { binder?.let { putBinder(HelperConstants.EXTRA_BINDER, it) } }
            }

            else -> null
        }
    }

    /**
     * Access needs ANY ONE of: our own UID, BIND_HELPER, or matching signers.
     *
     * Shared UIDs: Android grants permissions per UID, and a Binder call cannot say which
     * package in that UID made it. The signer check therefore requires every package in the
     * UID to match. Root (UID 0) passes the permission check automatically.
     */
    private fun enforceClient(uid: Int) {
        if (uid == Process.myUid()) return
        val context = context ?: throw SecurityException("No context")
        val granted = context.checkCallingPermission(HelperConstants.PERMISSION_BIND_HELPER) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && !signedLikeUs(context, uid)) {
            throw SecurityException("getBinder denied for UID $uid")
        }
    }

    /** Compares current signers (apkContentsSigners), not the key rotation history. */
    private fun signedLikeUs(context: Context, uid: Int): Boolean {
        val pm = context.packageManager
        val ours = signersOf(pm, context.packageName)
        val callers = pm.getPackagesForUid(uid).orEmpty()
        return ours.isNotEmpty() && callers.isNotEmpty() &&
            callers.all { signersOf(pm, it) == ours }
    }

    private fun signersOf(pm: PackageManager, packageName: String): Set<Signature> = try {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(
                    PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                )
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        info.signingInfo?.apkContentsSigners?.toSet().orEmpty()
    } catch (e: PackageManager.NameNotFoundException) {
        emptySet()
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
    ): Int = 0
}
