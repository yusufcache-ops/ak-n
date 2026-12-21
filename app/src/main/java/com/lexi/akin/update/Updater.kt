package com.lexi.akin.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.lexi.akin.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** GitHub'daki en yeni sürüm. */
data class UpdateInfo(val code: Int, val name: String, val notes: String, val apkUrl: String, val size: Long)

/** Arayüzde gösterilen güncelleme durumu. */
sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data object Failed : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState()
    data class Installing(val info: UpdateInfo) : UpdateState()
}

/**
 * GitHub sürümlerinden güncelleme: kendiliğinden kurmaz, "Güncelle"ye basınca indirip kurar.
 * Sürümler GitHub Actions tarafından "build-<sürüm kodu>" etiketiyle, içinde tek APK olacak şekilde yayınlanır.
 */
object Updater {
    private const val TAG = "Akin"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var lastCheck = 0L

    var state: UpdateState = UpdateState.Idle
        private set
    val listeners = mutableSetOf<(UpdateState) -> Unit>()

    private fun set(s: UpdateState) = main.post { state = s; listeners.toList().forEach { it(s) } }

    /** En yeni sürüm bilgisini GitHub yanıtından çıkarır; daha yeni değilse ya da APK yoksa null. */
    fun parseRelease(json: String, installedCode: Int): UpdateInfo? {
        val o = JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val code = o.optString("tag_name").substringAfter("build-", "").toIntOrNull() ?: return null
        if (code <= installedCode) return null
        val assets = o.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        val name = o.optString("name").ifBlank { "0.1.$code" }.removePrefix("Akın ").trim()
        return UpdateInfo(code, name, o.optString("body").trim(), apk.optString("browser_download_url"), apk.optLong("size"))
    }

    /** Sessizce denetler (zorlanmadıkça en fazla 10 dakikada bir). */
    fun check(force: Boolean = false) {
        val s = state
        if (s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Installing) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastCheck != 0L && now - lastCheck < 10 * 60_000L) return
        lastCheck = now
        if (force) set(UpdateState.Checking)
        Thread {
            try {
                val c = (URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 10_000; readTimeout = 15_000
                }
                val info = when (c.responseCode) {
                    200 -> parseRelease(c.inputStream.bufferedReader().readText(), BuildConfig.VERSION_CODE)
                    404 -> null // henüz sürüm yok
                    else -> error("HTTP ${c.responseCode}")
                }
                set(if (info != null) UpdateState.Available(info) else UpdateState.UpToDate)
            } catch (e: Exception) {
                Log.w(TAG, "Güncelleme denetlenemedi", e)
                set(if (force) UpdateState.Failed else UpdateState.Idle)
            }
        }.start()
    }

    /** İndirir ve sistem kurulum penceresini açar. */
    fun install(ctx: Context) {
        val info = (state as? UpdateState.Available)?.info ?: return
        val app = ctx.applicationContext
        set(UpdateState.Downloading(info, 0))
        Thread {
            try {
                val file = File(app.cacheDir, "akin-${info.code}.apk")
                download(info, file) { p -> set(UpdateState.Downloading(info, p)) }
                set(UpdateState.Installing(info))
                installApk(app, file)
            } catch (e: Exception) {
                Log.e(TAG, "Güncelleme indirilemedi", e)
                set(UpdateState.Available(info)) // tekrar denenebilsin
            }
        }.start()
    }

    /** Kurulum bitti ya da iptal edildi (InstallReceiver bildirir). */
    internal fun installFinished(ok: Boolean) {
        val s = state
        if (!ok && s is UpdateState.Installing) set(UpdateState.Available(s.info))
    }

    private fun download(info: UpdateInfo, out: File, progress: (Int) -> Unit) {
        val c = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
        c.instanceFollowRedirects = true
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
        var done = 0L; var last = -1
        c.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n
                    if (total > 0) { val p = (done * 100 / total).toInt().coerceIn(0, 100); if (p != last) { last = p; progress(p) } }
                }
            }
        }
    }

    private fun installApk(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apk.inputStream().use { input -> s.openWrite("akin.apk", 0, apk.length()).use { out -> input.copyTo(out); s.fsync(out) } }
            val intent = Intent(ctx, InstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }
}
