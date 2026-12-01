package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.isLogin
import me.kofua.qmhelper.utils.sCaches
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.uin
import me.kofua.qmhelper.utils.webJsonPost
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

internal object CoinCenterSignIn {
    private const val endpoint = "https://u6.y.qq.com/cgi-bin/musics.fcg"
    private const val service = "music.actCenter.ActCenterSignNewSvr"
    private const val activityId = "Z25hHGi"
    private const val claimed = 1
    private const val claimable = 2
    private val activityParams = mapOf("ActID" to activityId)
    private val sceneParams = activityParams + ("ScenesID" to "2")

    @Synchronized
    fun run() {
        if (!sPrefs.getBoolean("daily_sign_in", false)) return
        val account = uin().takeIf { isLogin() && it.isNotBlank() && it != "0" } ?: run {
            Log.i("金币中心：登录状态尚未就绪")
            return
        }
        val date = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        val day = "${date.get(Calendar.YEAR)}-${date.get(Calendar.DAY_OF_YEAR)}"
        val recordKey = "${account}_coin_center_sign_in_record"
        if (sCaches.getString(recordKey, null) == day) return

        fun stillEnabled() = sPrefs.getBoolean("daily_sign_in", false) && isLogin() && uin() == account

        runCatching {
            var info = summary() ?: return
            if (info.optInt("IsSignIn", -1) == 0) {
                if (!stillEnabled()) return
                if (!accepted("SignIn", sceneParams)) return
                info = summary() ?: return
            }
            if (info.optInt("IsSignIn", -1) != 1) {
                Log.w("金币中心：服务端未确认今日签到（${info.optInt("IsSignIn", -1)}）")
                return
            }

            // 金币中心以连续签到数作为当天普通任务在 ContinueTaskList 中的下标。
            val index = info.optInt("ContinueSignInCount", -1)
            val task = if (index >= 0) taskAt(index) else null
            val id = task?.opt("ID")
            if (task == null || ((id !is String || id.isBlank()) && id !is Number)) {
                Log.w("金币中心：未找到当天普通签到任务（下标 $index）")
                return
            }

            when (val state = task.optInt("State", -1)) {
                claimed -> Log.i("金币中心：今日普通签到奖励已领取")
                claimable -> {
                    if (!stillEnabled()) return
                    if (!accepted("AwardPrize", activityParams + ("TaskID" to requireNotNull(id)))) return
                    Log.done("金币中心：普通签到奖励已领取")
                }
                else -> {
                    Log.w("金币中心：普通任务当前不可领取（状态 $state）")
                    return
                }
            }
            if (stillEnabled()) sCaches.edit { putString(recordKey, day) }
        }.onFailure { Log.w("金币中心：签到检查失败（${it.javaClass.simpleName}）") }
    }

    private fun accepted(method: String, params: Map<String, Any>): Boolean {
        val data = request(method, params) ?: return false
        val code = data.optInt("retCode", -1)
        if (code == 0) return true
        Log.w("金币中心：$method 被服务端拒绝（$code）")
        return false
    }

    private fun summary(): JSONObject? {
        val data = request("GetSignInSummary", activityParams) ?: return null
        return data.optJSONObject("Info").also {
            if (it == null) Log.w("金币中心：响应缺少签到状态（${data.optInt("retCode", -1)}）")
        }
    }

    private fun taskAt(index: Int): JSONObject? {
        val tasks = request("GetSignInTaskList", sceneParams)
            ?.optJSONObject("TaskListInfo")?.optJSONObject("TaskList") ?: return null
        return tasks.optJSONObject("ContinueTaskList")?.optJSONObject(index.toString())
            ?: tasks.optJSONArray("ContinueTaskList")?.optJSONObject(index)
    }

    private fun request(method: String, params: Map<String, Any>): JSONObject? {
        val raw = webJsonPost(endpoint, service, method, params) ?: run {
            Log.w("金币中心：$method 未收到有效响应")
            return null
        }
        val response = JSONObject(raw)
        val result = response.optJSONObject("req_0") ?: return null
        val code = result.optInt("code", -1)
        if (response.optInt("code", -1) != 0 || code != 0) {
            Log.w("金币中心：$method 请求失败（$code）")
            return null
        }
        return result.optJSONObject("data")
    }
}
