package com.qb.trolldroid

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ApkReviewDetails(
    val file: File,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val permissions: List<String>,
    val icon: ImageBitmap?
)

object ApkInspector {
    @Suppress("DEPRECATION")
    suspend fun inspect(context: Context, file: File): ApkReviewDetails = withContext(Dispatchers.IO) {
        val packageManager = context.packageManager
        val packageInfo = packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_PERMISSIONS)
            ?: error("Android could not read package metadata from this APK")

        val appInfo = packageInfo.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }
        val appName = appInfo?.loadLabel(packageManager)?.toString()?.takeIf(String::isNotBlank)
            ?: file.nameWithoutExtension
        val icon = runCatching {
            appInfo?.loadIcon(packageManager)?.toBitmap(96, 96)?.asImageBitmap()
        }.getOrNull()

        ApkReviewDetails(
            file = file,
            appName = appName,
            packageName = packageInfo.packageName,
            versionName = packageInfo.versionName ?: "Unknown",
            versionCode = packageInfo.longVersionCode,
            minSdk = appInfo?.minSdkVersion,
            targetSdk = appInfo?.targetSdkVersion,
            permissions = packageInfo.requestedPermissions?.toList().orEmpty(),
            icon = icon
        )
    }
}
