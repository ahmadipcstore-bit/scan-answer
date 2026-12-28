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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Public manifest checked at every app launch / login (fallback mirrors). */
const val UPDATE_MANIFEST_URL =
    "https://raw.githubusercontent.com/ahmadipcstore-bit/scan-answer/main/update.json"

private const val UPDATE_MANIFEST_MIRROR_URL =
    "https://cdn.jsdelivr.net/gh/ahmadipcstore-bit/scan-answer@main/update.json"

private const val UPDATE_DIRECT_APK_TEMPLATE =
    "https://github.com/ahmadipcstore-bit/scan-answer/releases/download/v%s/ScanAnswer-v%s-release.apk"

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

    // GitHub raw/release domains are unreliable on some Iranian networks, so the
    // manifest and APK are fetched through the Cloudflare Worker first. Direct
    // GitHub and jsDelivr remain as fallbacks. The Worker domain is resolved to
    // Cloudflare edge IPs first for the same reason as BackendApi.
    private val manifestClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(BackendApi.workerDns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(BackendApi.workerDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Returns the remote update when its versionCode is newer, otherwise null. */
    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        val json = fetchManifest()
        val remoteCode = json.optInt("versionCode", 0)
        if (remoteCode <= BuildConfig.VERSION_CODE) return@withContext null
        val apkUrl = json.optString("apkUrl").trim()
        if (apkUrl.isBlank() || !apkUrl.startsWith("https://")) {
            throw IllegalStateException("لینک به‌روزرسانی در سرور نامعتبر است.")
        }
        val versionName = json.optString("versionName", "").trim()
            .ifBlank { remoteCode.toString() }
        UpdateInfo(
            versionCode = remoteCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = json.optString("sha256", "").trim(),
            notes = json.optString("notes", "").trim()
        )
    }

    private fun fetchManifest(): JSONObject {
        val ts = System.currentTimeMillis()
        val candidates = listOf(
            "$BACKEND_BASE_URL/api/update?ts=$ts",
            "$UPDATE_MANIFEST_URL?ts=$ts",
            "$UPDATE_MANIFEST_MIRROR_URL?ts=$ts"
        )
        var lastError: Exception? = null
        for (url in candidates) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "PasokhYar-Updater")
                    .build()
                manifestClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("کد ${response.code}")
                    }
                    val raw = response.body?.string().orEmpty()
                    val json = JSONObject(raw)
                    if (json.optInt("versionCode", 0) <= 0) {
                        throw IllegalStateException("اطلاعات نسخه نامعتبر است.")
                    }
                    return json
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "بررسی به‌روزرسانی ناموفق بود. اتصال اینترنت خود را بررسی کرده و دوباره تلاش کنید.",
            lastError
        )
    }

    private fun downloadCandidates(info: UpdateInfo): List<String> {
        val version = info.versionName.ifBlank { info.versionCode.toString() }
        val direct = String.format(UPDATE_DIRECT_APK_TEMPLATE, version, version)
        val proxy = "$BACKEND_BASE_URL/api/download?vc=${info.versionCode}"
        return listOf(info.apkUrl, proxy, direct)
            .map { it.trim() }
            .filter { it.startsWith("https://") }
            .distinct()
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
        var lastError: Exception? = null
        for (url in downloadCandidates(info)) {
            if (temp.exists()) temp.delete()
            onProgress(0)
            try {
                downloadFrom(url, temp, info, onProgress)
                verifyDownloadedApk(context, temp, info)
                if (file.exists()) file.delete()
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
                    temp.delete()
                }
                onProgress(100)
                return@withContext file
            } catch (e: Exception) {
                lastError = e
                if (temp.exists()) temp.delete()
            }
        }
        val detail = (lastError as? IllegalStateException)?.message
            ?.takeIf { it.contains("معتبر نیست") || it.contains("امضا") || it.contains("هم‌خوانی") }
        throw IllegalStateException(
            detail ?: "دانلود به‌روزرسانی ناموفق بود. اتصال اینترنت خود را بررسی کرده و دوباره تلاش کنید.",
            lastError
        )
    }

    private fun downloadFrom(
        url: String,
        temp: File,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/octet-stream")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "PasokhYar-Updater")
            .build()
        downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("دانلود به‌روزرسانی ناموفق بود (کد ${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("فایل به‌روزرسانی خالی است.")
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastPct = -2
            body.byteStream().use { input ->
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
