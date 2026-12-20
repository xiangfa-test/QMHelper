package me.kofua.qmhelper.hook

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kofua.qmhelper.utils.*
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal object DailySignIn {
    private const val endpoint = "https://u6.y.qq.com/cgi-bin/musics.fcg"
    private const val retryDelay = 30 * 60 * 1000L
    private val zone = ZoneId.of("Asia/Shanghai")
    private var scheduled: Job? = null

    // Called from the main thread at startup and when an Activity returns to the foreground.
    fun schedule() {
        if (scheduled?.isActive == true || !anyEnabled()) return
        scheduled = mainScope.launch(Dispatchers.IO) {
            delay(8_000)
            if (!anyEnabled()) return@launch
            val account = currentAccount() ?: run {
                Log.i("自动签到：登录状态尚未就绪，稍后再检查一次")
                delay(12_000)
                currentAccount()
            } ?: run {
                Log.i("自动签到：暂未登录，返回 QQ 音乐时会再检查")
                return@launch
            }
            val date = LocalDate.now(zone)
            launch {
                attempt(account, date, CoinCenterSignIn.PREF_ENABLED, "coin_center_sign_in",
                    "${date.year}-${date.dayOfYear}", "金币中心", CoinCenterSignIn::run)
            }
            launch {
                attempt(account, date, VipStationSignIn.PREF_ENABLED, "vip_station_sign_in",
                    "${date.year * 100 + date.monthValue}-${date.dayOfMonth}", "会员星动福利站") { allowed ->
                    VipStationSignIn.run(date, allowed)
                }
            }
            launch {
                attempt(account, date, VipLevelSignIn.PREF_ENABLED, "vip_level_sign_in", date.toString(),
                    "会员等级", VipLevelSignIn::run)
            }
        }
    }

    private fun enabled(key: String) = sPrefs.getBoolean(key, false)

    internal fun anyEnabled() = enabled(CoinCenterSignIn.PREF_ENABLED) ||
        enabled(VipStationSignIn.PREF_ENABLED) || enabled(VipLevelSignIn.PREF_ENABLED)

    private fun currentAccount() = runCatching {
        if (isLogin()) uin().takeIf { it.isNotBlank() && it != "0" } else null
    }.onFailure { Log.w("自动签到：读取登录状态失败（${it.javaClass.simpleName}）") }.getOrNull()

    private fun attempt(
        account: String, date: LocalDate, key: String, cacheSuffix: String, day: String, label: String,
        action: (() -> Boolean) -> Boolean,
    ) {
        fun allowed() = enabled(key) && currentAccount() == account && LocalDate.now(zone) == date
        if (!allowed()) {
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("sign:$cacheSuffix", "NOT_ELIGIBLE")
            return
        }
        val cache = sCaches
        val record = "${account}_${cacheSuffix}_record"
        val retry = "${account}_${cacheSuffix}_retry_at"
        if (cache.getString(record, null) == day) {
            Log.i("$label：今日已完成，跳过")
            return
        }
        val now = System.currentTimeMillis()
        val retryAt = cache.getLong(retry, 0L)
        if (retryAt - now in 1L..retryDelay &&
            Instant.ofEpochMilli(retryAt - retryDelay).atZone(zone).toLocalDate() == date
        ) {
            Log.i("$label：上次结果未确认，暂缓重试")
            return
        }
        cache.edit(commit = true) { putLong(retry, now + retryDelay) }
        val operation = if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.begin("sign:$cacheSuffix") else null
        Log.i("$label：开始检查今日签到")
        runCatching {
            if (action(::allowed) && allowed()) {
                cache.edit {
                    putString(record, day)
                    remove(retry)
                }
                operation?.end("CONFIRMED")
            } else operation?.end("UNCONFIRMED")
        }.onFailure {
            operation?.end(it.javaClass.simpleName)
            Log.w("$label：签到检查失败（${it.javaClass.simpleName}）")
        }
    }

    fun request(label: String, service: String, method: String, params: Map<String, Any>): JSONObject? {
        val raw = webJsonPost(endpoint, service, method, params) ?: run {
            Log.w("$label：$method 未收到有效响应")
            return null
        }
        val response = JSONObject(raw)
        val result = response.optJSONObject("req_0")
        val outerCode = response.optInt("code", -1)
        val code = result?.optInt("code", -1)
        if (result == null || outerCode != 0 || code != 0) {
            Log.w("$label：$method 请求失败（响应 $outerCode，接口 $code）")
            return null
        }
        return result.optJSONObject("data").also {
            if (it == null) Log.w("$label：$method 缺少响应数据")
        }
    }
}
