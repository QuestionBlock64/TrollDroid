package com.qb.trolldroid

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

object SamsungPreFlightHelper {
    fun requiresAutoBlockerWarning(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun openSecuritySettings(context: Context) {
        val appContext = context.applicationContext
        try {
            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: SecurityException) {
            appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
