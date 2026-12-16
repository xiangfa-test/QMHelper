package me.kofua.qmhelper.setting

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import me.kofua.qmhelper.utils.Log
import org.json.JSONArray
import org.json.JSONObject

internal data class MusicEasterEgg(val menuTitle: String, val songMid: String) {
    companion object {
        val current = MusicEasterEgg("赞美挽昼女士！", "001bJ9vS49MmOi")
        private const val CHANNEL = "qmhelper.music_easter_egg"
    }

    val unlockToken get() = "$songMid:$menuTitle"

    fun announce(host: Context) {
        Toast.makeText(host, menuTitle, Toast.LENGTH_SHORT).show()
        runCatching {
            val manager = host.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Q 音助手彩蛋", NotificationManager.IMPORTANCE_DEFAULT))
            val notice = Notification.Builder(host, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Q 音助手彩蛋").setContentText(menuTitle).setAutoCancel(true).build()
            manager.notify(CHANNEL, 1, notice)
        }.onFailure { Log.w("彩蛋通知未发送：${it.javaClass.simpleName}") }
    }

    fun playbackUri(): Uri {
        val params = JSONObject()
            .put("song", JSONArray().put(JSONObject().put("songmid", songMid)))
            .put("action", "play").put("index", "0").put("from", 0)
        return Uri.parse("qqmusic://qq.com/media/playSonglist").buildUpon()
            .appendQueryParameter("p", params.toString()).build()
    }
}
