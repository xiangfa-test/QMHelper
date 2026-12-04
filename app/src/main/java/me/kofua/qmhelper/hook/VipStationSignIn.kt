package me.kofua.qmhelper.hook

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.handler
import me.kofua.qmhelper.utils.isLogin
import me.kofua.qmhelper.utils.mainScope
import me.kofua.qmhelper.utils.post
import me.kofua.qmhelper.utils.sCaches
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.toJSONObject
import me.kofua.qmhelper.utils.uin
import me.kofua.qmhelper.utils.webJsonPost
import java.util.Calendar
import java.util.TimeZone

internal object VipStationSignIn {
    const val PREF_ENABLED = "vip_station_sign_in"

    fun scheduleIfEnabled() {
        if (sPrefs.getBoolean(PREF_ENABLED, false)) {
            handler.post(8000L) { mainScope.launch(Dispatchers.IO) { run() } }
        }
    }

    @Synchronized
    private fun run() {
        if (!isLogin()) {
            Log.i("会员星动福利站：宿主登录状态尚未就绪")
            return
        }
        val account = uin()
        if (account.isBlank() || account == "0") {
            Log.i("会员星动福利站：未取得登录账号")
            return
        }
        val date = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        val month = date.get(Calendar.YEAR) * 100 + date.get(Calendar.MONTH) + 1
        val day = date.get(Calendar.DAY_OF_MONTH)
        val dateKey = "$month-$day"
        val recordKey = "${account}_vip_station_sign_in_record"
        if (sCaches.getString(recordKey, null) == dateKey) return

        fun request(method: String, params: Map<String, Any> = emptyMap()): org.json.JSONObject? {
            val response = webJsonPost(
                "https://u6.y.qq.com/cgi-bin/musics.fcg",
                "music.vipcgi.RenewalPlaySignInCgi", method, params,
            )?.toJSONObject()?.optJSONObject("req_0") ?: return null
            val code = response.optInt("code", -1)
            if (code != 0) {
                Log.w("会员星动福利站：$method 返回 $code")
                return null
            }
            return response.optJSONObject("data")
        }

        fun todayStatus(): Int? {
            val days = request("GetMonthSignInData", mapOf("month" to month))
                ?.optJSONArray("days") ?: return null
            return (0 until days.length()).asSequence()
                .mapNotNull { days.optJSONObject(it) }
                .firstOrNull { it.optInt("day") == day }
                ?.optInt("signInStatus", -1)
        }

        runCatching {
            when (todayStatus()) {
                2 -> Log.i("会员星动福利站：今日已签到")
                1 -> {
                    if (!isLogin() || uin() != account) return
                    request("RenewalPlaySignIn") ?: return
                    if (todayStatus() != 2) {
                        Log.w("会员星动福利站：签到后未确认今日状态")
                        return
                    }
                    handler.post { BannerTips.success(R.string.vip_station_sign_in_success) }
                    Log.done("会员星动福利站：今日签到成功")
                }

                else -> {
                    Log.w("会员星动福利站：未能确认今日签到状态")
                    return
                }
            }
            sCaches.edit { putString(recordKey, dateKey) }
        }.onFailure { Log.w("会员星动福利站：签到检查失败（${it.javaClass.simpleName}）") }
    }
}
