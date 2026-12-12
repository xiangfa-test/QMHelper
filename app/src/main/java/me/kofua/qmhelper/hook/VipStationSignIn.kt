package me.kofua.qmhelper.hook

import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.handler
import me.kofua.qmhelper.utils.post
import java.time.LocalDate

internal object VipStationSignIn {
    const val PREF_ENABLED = "vip_station_sign_in"
    private const val service = "music.vipcgi.RenewalPlaySignInCgi"

    fun run(date: LocalDate, allowed: () -> Boolean): Boolean {
        fun todayStatus(): Int? {
            val month = date.year * 100 + date.monthValue
            val days = request("GetMonthSignInData", mapOf("month" to month))
                ?.optJSONArray("days") ?: return null
            return (0 until days.length()).asSequence()
                .mapNotNull { days.optJSONObject(it) }
                .firstOrNull { it.optInt("day") == date.dayOfMonth }
                ?.optInt("signInStatus", -1)
        }

        when (val status = todayStatus()) {
            2 -> Log.i("会员星动福利站：今日已签到")
            1 -> {
                if (!allowed()) return false
                request("RenewalPlaySignIn")
                if (todayStatus() != 2) {
                    Log.w("会员星动福利站：签到后未确认今日状态")
                    return false
                }
                if (allowed()) handler.post { BannerTips.success(R.string.vip_station_sign_in_success) }
                Log.done("会员星动福利站：今日签到成功")
            }
            else -> {
                Log.w("会员星动福利站：未能确认今日签到状态（$status）")
                return false
            }
        }
        return true
    }

    private fun request(method: String, params: Map<String, Any> = emptyMap()) =
        DailySignIn.request("会员星动福利站", service, method, params)
}
