package com.sahl.clock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors

/**
 * Checks GitHub Releases for AliSherif1309/SahlClock with zero-rate-limit redirect fallback.
 * Opens the verified release page or APK URL in the browser (no REQUEST_INSTALL_PACKAGES needed).
 */
object Updater {
    private const val REPO = "AliSherif1309/SahlClock"
    private const val ENDPOINT = "https://api.github.com/repos/$REPO/releases/latest"
    private const val WEB_LATEST_URL = "https://github.com/$REPO/releases/latest"
    const val INTERVAL = 24L * 60 * 60 * 1000
    private val worker = Executors.newSingleThreadExecutor()

    data class Release(val tag: String, val apkUrl: String, val pageUrl: String, val notes: String)
    internal data class HttpResponse(val code: Int, val body: String = "", val location: String? = null, val finalUrl: String? = null)

    fun compareVersions(left: String, right: String): Int? {
        fun parse(s: String): List<Int>? {
            if (!s.matches(Regex("[vV]?[0-9]+(?:\\.[0-9]+)*"))) return null
            return s.removePrefix("v").removePrefix("V").split('.').map { it.toIntOrNull() ?: return null }
        }
        val a = parse(left) ?: return null
        val b = parse(right) ?: return null
        for (i in 0 until maxOf(a.size, b.size)) {
            val c = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun validAsset(value: String): Boolean = try {
        val u = URI(value)
        u.scheme == "https" && u.host == "github.com" && u.port == -1 && u.userInfo == null &&
            u.query == null && u.fragment == null && u.rawPath.startsWith("/$REPO/releases/download/") &&
            !u.rawPath.contains('%') && !u.rawPath.contains('\\')
    } catch (_: Exception) {
        false
    }

    fun parseRelease(json: String): Release {
        val o = JSONObject(json)
        val tag = o.getString("tag_name")
        require(compareVersions(tag, tag) != null && !o.optBoolean("draft") && !o.optBoolean("prerelease"))
        val expected = "SahlClock-v${tag.removePrefix("v").removePrefix("V")}.apk"
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull {
            it.optString("name") == expected && validAsset(it.optString("browser_download_url"))
        }?.getString("browser_download_url") ?: throw IOException("No signed release asset")
        val notes = o.optString("body").lineSequence().firstOrNull { it.isNotBlank() && !it.trim().startsWith("#") }?.trim()?.take(300) ?: ""
        return Release(tag, apk, "https://github.com/$REPO/releases/tag/$tag", notes)
    }

    private fun parseTagFromUrl(url: String): String? {
        val marker = "/releases/tag/"
        val idx = url.indexOf(marker)
        if (idx < 0) return null
        val tag = url.substring(idx + marker.length).substringBefore('?').substringBefore('#').substringBefore('/').trim()
        return tag.takeIf { it.isNotEmpty() && compareVersions(it, it) != null }
    }

    internal fun fetchWithFallback(
        apiRequest: () -> HttpResponse,
        webRequest: () -> HttpResponse,
    ): Release {
        val apiError: Throwable? = try {
            val r = apiRequest()
            if (r.code == 200) return parseRelease(r.body)
            IOException("HTTP ${r.code}")
        } catch (e: Exception) {
            e
        }
        val web = webRequest()
        val loc = if (web.code in 300..399) web.location else web.finalUrl
        val tag = loc?.let(::parseTagFromUrl) ?: throw apiError ?: IOException("No release tag")
        val norm = tag.removePrefix("v").removePrefix("V")
        return Release(
            tag = tag,
            apkUrl = "https://github.com/$REPO/releases/download/$tag/SahlClock-v$norm.apk",
            pageUrl = "https://github.com/$REPO/releases/tag/$tag",
            notes = "",
        )
    }

    private fun fetch(): Release = fetchWithFallback(
        apiRequest = {
            val c = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SahlClock-Android")
            }
            try {
                val code = c.responseCode
                val body = if (code == 200) c.inputStream.bufferedReader().use { it.readText() } else ""
                HttpResponse(code, body, c.getHeaderField("Location"), c.url?.toString())
            } finally {
                c.disconnect()
            }
        },
        webRequest = {
            val c = (URL(WEB_LATEST_URL).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "SahlClock-Android")
            }
            try {
                HttpResponse(c.responseCode, "", c.getHeaderField("Location"), c.url?.toString())
            } finally {
                c.disconnect()
            }
        },
    )

    fun check(activity: Activity, manual: Boolean, callback: (Result<Release?>) -> Unit) {
        val prefs = activity.getSharedPreferences("sahl_updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && (!ClockPrefs.autoUpdate(activity) || (now - prefs.getLong("last", 0L) in 0 until INTERVAL))) return
        prefs.edit().putLong("last", now).apply()
        worker.execute {
            val res = runCatching {
                fetch().takeIf { (compareVersions(it.tag, BuildConfig.VERSION_NAME) ?: 0) > 0 }
            }
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) callback(res)
            }
        }
    }

    fun openRelease(ctx: Context, release: Release) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
