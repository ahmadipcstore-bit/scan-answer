package ir.scananswer.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Public manifest checked at every app launch / login. */
const val UPDATE_MANIFEST_URL =
    "https://raw.githubusercontent.com/ahmadipcstore-bit/scan-answer/main/update.json"

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String
)

sealed interface UpdateState {
    object Checking : UpdateState
    object UpToDate : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Int) : UpdateState
    data class ReadyToInstall(val info: UpdateInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

object UpdateManager {

    /** Returns the remote update when its versionCode is newer, otherwise null. */
    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        val url = UPDATE_MANIFEST_URL + "?ts=" + System.currentTimeMillis()
        val conn = openFollowingRedirects(url, "application/json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("بررسی به‌روزرسانی ناموفق بود (کد $code).")
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(text)
            val remoteCode = json.optInt("versionCode", 0)
            if (remoteCode <= BuildConfig.VERSION_CODE) return@withContext null
            val apkUrl = json.optString("apkUrl").trim()
            if (apkUrl.isBlank() || !apkUrl.startsWith("https://")) {
                throw IllegalStateException("لینک به‌روزرسانی در سرور نامعتبر است.")
            }
            UpdateInfo(
                versionCode = remoteCode,
                versionName = json.optString("versionName", remoteCode.toString()),
                apkUrl = apkUrl,
                sha256 = json.optString("sha256", "").trim(),
                notes = json.optString("notes", "").trim()
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads the new APK (if not already cached), checks its SHA-256, package and signature. */
    suspend fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "update-${info.versionCode}.apk")

        if (file.exists() && file.length() > 0L) {
            val cachedOk = info.sha256.isBlank() ||
                sha256File(file).equals(info.sha256, ignoreCase = true)
            if (cachedOk) {
                try {
                    verifyDownloadedApk(context, file, info)
                    onProgress(100)
                    return@withContext file
                } catch (_: Exception) {
                    file.delete()
                }
            } else {
                file.delete()
            }
        }

        val temp = File(dir, "update-${info.versionCode}.apk.part")
        if (temp.exists()) temp.delete()

        val conn = openFollowingRedirects(info.apkUrl, "application/octet-stream")
        var completed = false
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("دانلود به‌روزرسانی ناموفق بود (کد $code).")
            }
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastPct = -2
            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (info.sha256.isNotBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(info.sha256, ignoreCase = true)) {
                    throw IllegalStateException("فایل به‌روزرسانی معتبر نیست (checksum نامطابق است).")
                }
            }
            verifyDownloadedApk(context, temp, info)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            completed = true
            onProgress(100)
            file
        } finally {
            conn.disconnect()
            if (!completed && temp.exists()) temp.delete()
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Opens the system package installer. Caller must ensure permission is granted. */
    fun launchInstaller(context: Context, file: File) {
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            throw IllegalStateException("برای نصب به‌روزرسانی، اجازهٔ نصب برنامه‌های ناشناس را فعال کنید.")
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun openFollowingRedirects(url: String, accept: String): HttpURLConnection {
        var current = URL(url)
        repeat(6) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "ScanAnswer-Updater")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (!location.isNullOrBlank()) {
                    current = URL(current, location)
                    return@repeat
                }
                throw IllegalStateException("ریدایرکت نامعتبر در سرور به‌روزرسانی.")
            }
            return conn
        }
        throw IllegalStateException("تعداد ریدایرکت‌های سرور به‌روزرسانی زیاد است.")
    }

    private fun verifyDownloadedApk(context: Context, file: File, info: UpdateInfo) {
        val pm = context.packageManager
        val archive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
        } ?: throw IllegalStateException("فایل به‌روزرسانی یک APK معتبر نیست.")
        if (archive.packageName != context.packageName) {
            throw IllegalStateException("بستهٔ به‌روزرسانی مربوط به این برنامه نیست.")
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode
        }
        if (archiveCode < info.versionCode) {
            throw IllegalStateException("نسخهٔ داخل فایل به‌روزرسانی با اطلاعات سرور هم‌خوانی ندارد.")
        }
        val current = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        val archiveCert = firstCertDigest(archive)
        val currentCert = firstCertDigest(current)
        if (archiveCert == null || currentCert == null ||
            !MessageDigest.isEqual(archiveCert, currentCert)
        ) {
            throw IllegalStateException(
                "امضای دیجیتال فایل به‌روزرسانی با نسخهٔ نصب‌شده یکسان نیست؛ نصب ممکن نیست."
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun firstCertDigest(pkg: PackageInfo): ByteArray? {
        val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = pkg.signingInfo
            val signers = if (si != null && si.hasMultipleSigners()) {
                si.apkContentsSigners
            } else {
                si?.signingCertificateHistory
            }
            signers?.firstOrNull()?.toByteArray()
        } else {
            pkg.signatures?.firstOrNull()?.toByteArray()
        }
        return certBytes?.let { sha256Bytes(it) }
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
