package app.tibyan.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.tibyan.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What the latest published release says about itself (the `update.json` asset of the latest GitHub release). */
data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val sha256: String?, val notes: String)

/**
 * Mandatory updates from the public GitHub releases of [BuildConfig.UPDATE_REPO].
 *
 * Privacy: the only network request is a plain download of `update.json` (and, when the user taps update,
 * of the APK) from github.com. Nothing about the user or their money is sent. The newest required version
 * is remembered, so once a newer release has been seen the app stays blocked offline too until updated.
 */
object Updates {
    private const val PREFS = "tibyan_updates"

    val enabled get() = BuildConfig.UPDATE_REPO.isNotBlank()
    private val manifestUrl get() = "https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest/download/update.json"

    /** A newer release the user must install, from the last check (works offline). */
    fun pending(ctx: Context): UpdateInfo? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = p.getInt("code", 0)
        if (code <= BuildConfig.VERSION_CODE) return null
        return UpdateInfo(code, p.getString("name", "") ?: "", p.getString("apk", "") ?: "", p.getString("sha", null), p.getString("notes", "") ?: "")
    }

    /** Asks GitHub for the latest release; returns it when it is newer than this install. Network errors → null. */
    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val info = runCatching {
            val c = open(manifestUrl)
            c.inputStream.bufferedReader().use { it.readText() }.let(::parse)
        }.getOrNull() ?: return@withContext pending(ctx)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("code", info.versionCode).putString("name", info.versionName).putString("apk", info.apkUrl)
            .putString("sha", info.sha256).putString("notes", info.notes).apply()
        info.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    fun parse(json: String): UpdateInfo {
        val o = JSONObject(json)
        val apk = o.getString("apkUrl")
        require(apk.startsWith("https://github.com/") || apk.startsWith("https://objects.githubusercontent.com/")) { "untrusted url" }
        return UpdateInfo(o.getInt("versionCode"), o.optString("versionName"), apk, o.optString("sha256").ifBlank { null }, o.optString("notes"))
    }

    /** Downloads the APK into the app cache, checks its SHA-256 and returns the file. [progress] gets 0..1. */
    suspend fun download(ctx: Context, info: UpdateInfo, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "tibyan-${info.versionCode}.apk")
        val c = open(info.apkUrl)
        val total = c.contentLengthLong.takeIf { it > 0 }
        val md = MessageDigest.getInstance("SHA-256")
        c.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    o.write(buf, 0, n); md.update(buf, 0, n); done += n
                    total?.let { progress((done.toFloat() / it).coerceIn(0f, 1f)) }
                }
            }
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (info.sha256 != null && !hex.equals(info.sha256, ignoreCase = true)) { out.delete(); error("checksum") }
        out
    }

    /** Hands the APK to Android's installer (the user confirms; Android checks it is signed with the same key). */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(5) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 10_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "Tibyan/${BuildConfig.VERSION_NAME}")
            }
            when (c.responseCode) {
                in 200..299 -> return c
                301, 302, 303, 307, 308 -> {
                    val next = URL(u, c.getHeaderField("Location"))
                    require(next.protocol == "https") { "insecure redirect" }
                    u = next; c.disconnect()
                }
                else -> { c.disconnect(); error("http ${c.responseCode}") }
            }
        }
        error("too many redirects")
    }
}
