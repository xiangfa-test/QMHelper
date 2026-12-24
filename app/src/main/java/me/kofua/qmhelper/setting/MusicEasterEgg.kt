package me.kofua.qmhelper.setting

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.sPrefs
import org.json.JSONArray
import org.json.JSONObject

internal data class MusicEasterEgg(
    val menuTitle: String,
    val introducedIn: String,
    val songId: Long? = null,
    val songMid: String? = null,
    val toastMessages: List<String> = listOf(menuTitle),
    val notificationText: String = menuTitle,
    val detailOnly: Boolean = false,
) {
    init {
        require((songId != null) xor (songMid != null))
        require(songId == null || songId > 0)
        require(songMid == null || songMid.isNotBlank())
        require(!detailOnly || songMid != null)
    }

    companion object {
        // 新彩蛋放在最前面，保留旧条目。解锁标记仍使用原来的歌曲和标题。
        val history = listOf(
            MusicEasterEgg(
                menuTitle = "朋友的酒",
                introducedIn = "测试版（377）",
                songMid = "003f74h73jn7jh",
                toastMessages = listOf("人生几十年~ 总会有风雨来陪~"),
                notificationText = "哦~~~~",
                detailOnly = true,
            ),
            MusicEasterEgg(
                menuTitle = "雾中观察者，被黑夜侵蚀者",
                introducedIn = "测试版（313）",
                songId = 599899506L,
                toastMessages = listOf("寒雾中的史前巨龙", "历史洪流交错时的沉默见证者"),
                notificationText = "她是一位观察者，也是黑夜的侵蚀者",
            ),
            MusicEasterEgg("赞美挽昼女士！", "1.5.1（303）", songMid = "001bJ9vS49MmOi"),
        )
        val current get() = history.first()

        const val UNLOCK_KEY = "unlocked_music_easter_egg"
        private const val REMINDER_KEY = "music_egg_reminded"

        fun remindOnSettingsOpen(host: Context) {
            runCatching {
                val prefs = sPrefs
                if (!current.needsReminder(prefs.getString(REMINDER_KEY, null))) return
                Toast.makeText(host.applicationContext, "星语者告诉你某个地方发生了变动", Toast.LENGTH_SHORT).show()
                prefs.edit { putString(REMINDER_KEY, current.unlockToken) }
            }.onFailure { Log.w("更新提示读取失败：${it.javaClass.simpleName}") }
        }

        private const val CHANNEL = "qmhelper.music_easter_egg"
    }

    val detailUrl get() = if (detailOnly) "https://y.qq.com/n/ryqq_v2/songDetail/$songMid" else null

    val unlockToken get() = "${songId ?: songMid}:$menuTitle"

    fun needsReminder(reminded: String?) = reminded != unlockToken

    fun announce(host: Context) {
        // 每段创建独立的 Toast，由系统按顺序展示。
        toastMessages.forEach { message ->
            Toast.makeText(host.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
        runCatching {
            val manager = host.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled()) return
            // 通知由宿主发送，未授权时保留上方 Toast。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Q 音助手彩蛋", NotificationManager.IMPORTANCE_DEFAULT))
            val notice = Notification.Builder(host, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Q 音助手彩蛋").setContentText(notificationText).setAutoCancel(true).build()
            // Lint 检查的是模块清单，实际使用的是上方已核验权限的宿主进程。
            @SuppressLint("NotificationPermission")
            manager.notify(CHANNEL, 1, notice)
        }.onFailure { Log.w("彩蛋通知未发送：${it.javaClass.simpleName}") }
    }

    fun hostUri(): Uri {
        detailUrl?.let { url ->
            return Uri.parse("qqmusic://qq.com/ui/openUrl").buildUpon()
                .appendQueryParameter("p", JSONObject().put("url", url).toString()).build()
        }
        val song = if (songId != null) JSONObject().put("songid", songId)
        else JSONObject().put("songmid", songMid)
        val params = JSONObject()
            .put("song", JSONArray().put(song))
            .put("action", "play").put("index", "0").put("from", 0)
        return Uri.parse("qqmusic://qq.com/media/playSonglist").buildUpon()
            .appendQueryParameter("p", params.toString()).build()
    }
}
