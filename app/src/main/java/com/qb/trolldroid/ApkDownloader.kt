package com.qb.trolldroid

import android.net.Uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ApkDownloader(private val cacheDirectory: File) {
    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun download(url: String, onProgress: suspend (received: Long, total: Long?) -> Unit): File = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(url.trim())
        require(parsed.scheme.equals("http", ignoreCase = true) || parsed.scheme.equals("https", ignoreCase = true)) {
            "Use a direct HTTP or HTTPS URL"
        }
        require(!parsed.host.isNullOrBlank()) { "The URL must include a host" }

        val request = Request.Builder().url(url.trim()).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Server returned HTTP ${response.code}")
            val body = response.body ?: throw IOException("The response had no file body")
            val total = body.contentLength().takeIf { it > 0L }
            val directory = File(cacheDirectory, "downloads").apply { mkdirs() }
            val temporary = File.createTempFile("download-", ".part", directory)
            try {
                var received = 0L
                body.byteStream().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            received += count
                            onProgress(received, total)
                        }
                    }
                }
                if (received < 4 || !isZipApk(temporary)) {
                    throw IOException("Downloaded file is not an APK ZIP (expected 50 4B 03 04 header)")
                }
                val output = File(directory, "trolldroid-${System.currentTimeMillis()}.apk")
                if (!temporary.renameTo(output)) throw IOException("Could not save downloaded APK")
                output
            } catch (error: Exception) {
                temporary.delete()
                throw error
            }
        }
    }

    private fun isZipApk(file: File): Boolean = file.inputStream().use { input ->
        val header = ByteArray(4)
        input.read(header) == 4 && header.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
    }
}
