package com.showtracker.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.showtracker.app.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val assetId: Long, val downloadUrl: String, val size: Long)

private data class GhRelease(val body: String? = null, val assets: List<GhAsset>? = null)
private data class GhAsset(
    val id: Long,
    val name: String,
    val size: Long,
    @SerializedName("browser_download_url") val url: String,
)

/**
 * Self-updater: reads the "latest" GitHub release that CI publishes, downloads the APK and
 * hands it to Android's installer. Because every build is signed with the same key, the update
 * installs in place and all shows and settings are kept.
 */
object Updater {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun Request.Builder.auth(token: String) = apply {
        if (token.isNotBlank()) header("Authorization", "Bearer ${token.trim()}")
    }

    /** Returns the newer build if one exists, or null when this copy is already current. */
    fun check(token: String): UpdateInfo? {
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/tags/latest")
            .header("Accept", "application/vnd.github+json")
            .auth(token)
            .build()
        val release = client.newCall(req).execute().use { resp ->
            when (resp.code) {
                200 -> Gson().fromJson(resp.body?.string(), GhRelease::class.java)
                401, 403, 404 -> throw IOException(
                    if (token.isBlank()) "Can't see the update page. The GitHub repo is private, so add a GitHub token below."
                    else "GitHub didn't accept the token (error ${resp.code}). Check that it can read ShowTracker."
                )
                else -> throw IOException("GitHub returned error ${resp.code}")
            }
        }
        val version = Regex("versionCode:\\s*(\\d+)").find(release.body.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            ?: throw IOException("Latest release has no version number yet")
        val apk = release.assets.orEmpty().firstOrNull { it.name.endsWith(".apk") }
            ?: throw IOException("Latest release has no APK attached")
        return if (version > BuildConfig.VERSION_CODE) UpdateInfo(version, apk.id, apk.url, apk.size) else null
    }

    /** Download the APK into the app's cache, reporting progress from 0 to 1. */
    fun download(context: Context, info: UpdateInfo, token: String, onProgress: (Float) -> Unit): File {
        // With a token, go through the API (works for private repos). OkHttp drops the
        // Authorization header when GitHub redirects to its file storage, which is what we want.
        val req = if (token.isNotBlank()) {
            Request.Builder()
                .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/assets/${info.assetId}")
                .header("Accept", "application/octet-stream")
                .auth(token)
                .build()
        } else {
            Request.Builder().url(info.downloadUrl).build()
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "ShowTracker-${info.versionCode}.apk")
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (error ${resp.code})")
            val body = resp.body ?: throw IOException("Download was empty")
            val total = body.contentLength().takeIf { it > 0 } ?: info.size
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        }
        return out
    }

    /** True if Android lets this app install updates; otherwise the user must allow it once. */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Hand the APK to Android's package installer. Android shows its own "Update this app?" prompt. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val intent = Intent(context, InstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pi.intentSender)
        }
    }
}
