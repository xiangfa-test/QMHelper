package me.kofua.qmhelper.setting

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.iterator
import me.kofua.qmhelper.utils.mainScope
import me.kofua.qmhelper.utils.sCaches
import me.kofua.qmhelper.utils.showMessageDialog
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.toUri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

internal object ReleaseUpdateChecker {
    private const val LAST_CHECK_KEY = "fork_last_check_update_time"
    private const val LATEST_VERSION_KEY = "fork_latest_version"
    private const val CHECK_INTERVAL_MS = 10 * 60 * 1000L

    fun hasCachedUpdate(): Boolean = !sCaches.getString(LATEST_VERSION_KEY, "").isNullOrEmpty()

    fun check(dialog: Boolean, force: Boolean, activity: () -> Activity?) = mainScope.launch(Dispatchers.IO) {
        val lastCheckTime = sCaches.getLong(LAST_CHECK_KEY, 0L)
        if (!force && System.currentTimeMillis() - lastCheckTime < CHECK_INTERVAL_MS)
            return@launch ModuleDiagnostics.result("update", "THROTTLED")
        val operation = ModuleDiagnostics.begin("update")
        val jsonArray = runCatching {
            val source = URL(string(R.string.releases_url))
            val response = readGitHubRelease(source) { connection ->
                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "HTTP ${connection.responseCode}"
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            }
            JSONArray(response)
        }.recoverCatching {
            ModuleDiagnostics.result("update", "API_FALLBACK", true)
            Log.w("GitHub Releases API 请求失败：${it.message}")
            val latest = URL(string(R.string.latest_release_url))
            readGitHubRelease(latest) { connection ->
                connection.instanceFollowRedirects = false
                val location = connection.getHeaderField("Location")
                val tag = location?.let { target ->
                    val uri = URL(latest, target)
                    uri.path.removePrefix("/xiangfa-test/QMHelper/releases/tag/")
                        .takeIf {
                            uri.host == latest.host &&
                                uri.path.startsWith("/xiangfa-test/QMHelper/releases/tag/") &&
                                parseReleaseVersion(it.removePrefix("v")) != null
                        }
                }
                checkNotNull(tag) { "GitHub 最新发布跳转不可用（HTTP ${connection.responseCode}）" }
                JSONArray().put(org.json.JSONObject().put("tag_name", tag))
            }
        }.getOrElse {
            operation?.end(it.javaClass.simpleName)
            Log.w(it.message ?: "检查更新失败")
            if (dialog) BannerTips.error(R.string.check_update_failed)
            return@launch
        }
        sCaches.edit { putLong(LAST_CHECK_KEY, System.currentTimeMillis()) }
        var latestVer = ""
        var latestVerTag = ""
        var changelog = ""
        for (result in jsonArray) {
            if (result.optBoolean("draft") || result.optBoolean("prerelease")) continue
            val tagName = result.optString("tag_name")
            val version = tagName.removePrefix("v")
            val latest = parseReleaseVersion(version) ?: continue
            val current = parseReleaseVersion(BuildConfig.MODULE_VERSION_NAME) ?: break
            if (latest > current) {
                latestVer = version
                latestVerTag = tagName
                changelog = result.optString("body").substringAfterLast("更新日志").trim()
                break
            }
        }
        operation?.end(when {
            latestVer.isEmpty() -> "NO_NEW_RELEASE"
            latestVer.endsWith("-hotfix") -> "HOTFIX"
            else -> "AVAILABLE"
        })
        if (latestVer.isNotEmpty()) {
            sCaches.edit { putString(LATEST_VERSION_KEY, latestVer) }
            if (latestVer.endsWith("-hotfix")) {
                HotfixGate.requireUpdate(latestVer)
                withContext(Dispatchers.Main) {
                    (me.kofua.qmhelper.utils.HookEnv.currentActivity ?: activity())?.let(HotfixGate::show)
                }
                return@launch
            }
            if (!dialog) return@launch
            withContext(Dispatchers.Main) {
                activity()?.showMessageDialog(
                    string(R.string.found_update_with_version, latestVer),
                    changelog,
                    string(R.string.update_now),
                    string(R.string.i_know)
                ) {
                    val uri = string(R.string.update_url, latestVerTag).toUri()
                    activity()?.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
            }
        } else {
            sCaches.edit { remove(LATEST_VERSION_KEY) }
            if (!dialog) return@launch
            BannerTips.success(R.string.no_update)
        }
    }

    private inline fun <T> readGitHubRelease(url: URL, read: (HttpURLConnection) -> T): T {
        val request = url.openConnection() as HttpURLConnection
        return try {
            request.connectTimeout = 8_000
            request.readTimeout = 8_000
            request.setRequestProperty("User-Agent", "QMHelper/${BuildConfig.MODULE_VERSION_NAME}")
            read(request)
        } finally {
            request.disconnect()
        }
    }
}
