package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.Log
import org.json.JSONObject

internal object CoinCenterSignIn {
    const val PREF_ENABLED = "daily_sign_in"
    private const val service = "music.actCenter.ActCenterSignNewSvr"
    private val activityParams = mapOf("ActID" to "Z25hHGi")
    private val sceneParams = activityParams + ("ScenesID" to "2")

    fun run(allowed: () -> Boolean): Boolean {
        var info = summary() ?: return false
        if (info.optInt("IsSignIn", -1) == 0) {
            if (!allowed()) return false
            accepted("SignIn", sceneParams)
            info = summary() ?: return false
        }
        if (info.optInt("IsSignIn", -1) != 1) {
            Log.w("金币中心：服务端未确认今日签到（${info.optInt("IsSignIn", -1)}）")
            return false
        }

        // For the normal reward, the host uses the continuous sign-in count as the task index.
        val index = info.optInt("ContinueSignInCount", -1)
        val task = if (index >= 0) taskAt(index) else null
        val id = task?.opt("ID")
        if (task == null || ((id !is String || id.isBlank()) && id !is Number)) {
            Log.w("金币中心：未找到当天普通签到任务（下标 $index）")
            return false
        }

        when (val state = task.optInt("State", -1)) {
            1 -> Log.i("金币中心：今日普通签到奖励已领取")
            2 -> {
                if (!allowed() || !accepted("AwardPrize", activityParams + ("TaskID" to requireNotNull(id)))) return false
                Log.done("金币中心：普通签到奖励已领取")
            }
            else -> {
                Log.w("金币中心：普通任务当前不可领取（状态 $state）")
                return false
            }
        }
        return true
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

    private fun request(method: String, params: Map<String, Any>) =
        DailySignIn.request("金币中心", service, method, params)
}
