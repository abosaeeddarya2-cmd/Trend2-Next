package com.trend2.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

internal data class AppUpdateManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val minSupportedVersionCode: Long,
    val mandatory: Boolean,
    val releaseNotes: String
)

internal object AppUpdater {
    private const val MANIFEST_PATH = "/app-updates/android/stable"
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L

    @Suppress("DEPRECATION")
    fun installedVersionCode(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
    }

    fun check(serverBase: String, installedPackage: String, installedVersionCode: Long): AppUpdateManifest? {
        val base = validateServerBase(serverBase)
        val connection = (URL(base + MANIFEST_PATH).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            require(code == HttpURLConnection.HTTP_OK) { "UPDATE_SERVER_HTTP_$code" }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_MANIFEST_BYTES) { "UPDATE_MANIFEST_TOO_LARGE" }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val manifest = AppUpdateManifest(
                packageName = json.getString("packageName"),
                versionCode = json.getLong("versionCode"),
                versionName = json.getString("versionName"),
                apkUrl = json.getString("apkUrl"),
                sha256 = json.getString("sha256").lowercase(),
                minSupportedVersionCode = json.optLong("minSupportedVersionCode", 1),
                mandatory = json.optBoolean("mandatory", false),
                releaseNotes = json.optString("releaseNotes", "")
            )
            require(manifest.packageName == installedPackage) { "UPDATE_PACKAGE_MISMATCH" }
            require(manifest.versionCode > installedVersionCode) { "NO_NEWER_VERSION" }
            require(manifest.minSupportedVersionCode > 0 && manifest.minSupportedVersionCode <= manifest.versionCode) { "UPDATE_MIN_VERSION_INVALID" }
            require(manifest.sha256.matches(Regex("^[a-f0-9]{64}$"))) { "UPDATE_SHA256_INVALID" }
            validateHttpsUrl(manifest.apkUrl)
            require(manifest.versionName.length in 1..40) { "UPDATE_VERSION_NAME_INVALID" }
            return manifest
        } finally {
            connection.disconnect()
        }
    }

    fun download(context: Context, manifest: AppUpdateManifest): File {
        validateHttpsUrl(manifest.apkUrl)
        val updateDir = File(context.filesDir, "updates").apply { mkdirs() }
        val finalFile = File(updateDir, "trend2-${manifest.versionCode}.apk")
        val partialFile = File(updateDir, "trend2-${manifest.versionCode}.apk.part")
        partialFile.delete()
        var current = URL(manifest.apkUrl)
        var connection: HttpURLConnection? = null
        try {
            var redirects = 0
            while (true) {
                connection = (current.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    require(redirects++ < 4) { "UPDATE_TOO_MANY_REDIRECTS" }
                    val location = connection.getHeaderField("Location") ?: error("UPDATE_REDIRECT_LOCATION_MISSING")
                    val next = URL(current, location)
                    validateHttpsUrl(next.toString())
                    connection.disconnect()
                    current = next
                    continue
                }
                require(code == HttpURLConnection.HTTP_OK) { "UPDATE_DOWNLOAD_HTTP_$code" }
                val announced = connection.contentLengthLong
                require(announced == -1L || announced in 1..MAX_APK_BYTES) { "UPDATE_APK_SIZE_INVALID" }
                var total = 0L
                val digest = MessageDigest.getInstance("SHA-256")
                connection.inputStream.use { input ->
                    FileOutputStream(partialFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_APK_BYTES) { "UPDATE_APK_TOO_LARGE" }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
                require(total > 0) { "UPDATE_APK_EMPTY" }
                val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                require(actualHash.equals(manifest.sha256, ignoreCase = true)) { "UPDATE_SHA256_MISMATCH" }
                val archiveInfo = context.packageManager.getPackageArchiveInfo(partialFile.absolutePath, 0)
                    ?: error("UPDATE_APK_PACKAGE_INVALID")
                val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    archiveInfo.longVersionCode
                } else {
                    archiveInfo.versionCode.toLong()
                }
                require(archiveInfo.packageName == manifest.packageName) { "UPDATE_APK_PACKAGE_MISMATCH" }
                require(archiveVersionCode == manifest.versionCode) { "UPDATE_APK_VERSION_MISMATCH" }
                finalFile.delete()
                require(partialFile.renameTo(finalFile)) { "UPDATE_FILE_FINALIZE_FAILED" }
                return finalFile
            }
        } catch (error: Exception) {
            partialFile.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    fun install(context: Context, apkFile: File) {
        require(apkFile.isFile && apkFile.length() > 0) { "UPDATE_FILE_MISSING" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permissionIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permissionIntent)
            throw IllegalStateException("INSTALL_PERMISSION_REQUIRED")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun validateServerBase(raw: String): String {
        val uri = URI(raw.trim().trimEnd('/'))
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443) && (uri.path.isNullOrBlank() || uri.path == "/") &&
            uri.query == null && uri.fragment == null) { "UPDATE_SERVER_HTTPS_BASE_REQUIRED" }
        return uri.toString().trimEnd('/')
    }

    private fun validateHttpsUrl(raw: String) {
        val uri = URI(raw)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) {
            "UPDATE_URL_MUST_BE_HTTPS"
        }
    }
}
