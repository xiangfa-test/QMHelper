package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.Log

internal object VipLevelSignIn {
    const val PREF_ENABLED = "vip_level_sign_in"
    private const val SIGNED = 20019

    fun run(allowed: () -> Boolean): Boolean = checkToday(allowed) { cmd ->
        val data = DailySignIn.request("会员等级", "music.lvz.MuFest13TaskSvr", "EveryDaySignLvzScore", mapOf("Cmd" to cmd))
        (data?.opt("Ret") as? Number)?.toInt()
    }.also { ok ->
        if (ok) Log.i("会员等级：已确认今日签到") else Log.w("会员等级：未确认今日签到，不标记完成")
    }

    internal fun checkToday(allowed: () -> Boolean, request: (String) -> Int?): Boolean {
        if (!allowed()) return false
        when (request("qry")) {
            SIGNED -> return true
            null -> return false
        }
        if (!allowed()) return false
        return when (request("get")) {
            SIGNED -> true
            0 -> allowed() && request("qry") == SIGNED
            else -> false
        }
    }
}
