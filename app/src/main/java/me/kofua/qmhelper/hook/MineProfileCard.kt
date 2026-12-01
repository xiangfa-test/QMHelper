package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.getResId
import me.kofua.qmhelper.utils.sPrefs

internal object MineProfileCard {
    fun install(host: HostApi): Int {
        if (!HomePageHook.supportsMinePullRemoval) return 0
        val hideVip = sPrefs.getBoolean("hide_mine_profile_vip", false)
        val hideCash = sPrefs.getBoolean("hide_mine_profile_cash", false)
        val hideCoin = sPrefs.getBoolean("hide_mine_profile_coin", false)
        val hideStreak = sPrefs.getBoolean("hide_mine_profile_streak", false)
        if (!hideVip && !hideCash && !hideCoin && !hideStreak) return 0

        val owner = host.clazz(ClassLocator(
            "com.tencent.qqmusic.fragment.mymusic.userinfo.p0", "我的页个人卡片",
        ))
        val booleanType = Boolean::class.javaPrimitiveType
        val installed = host.hookAfterConstructor(
            owner, arrayOf(View::class.java, booleanType, booleanType, booleanType, booleanType, booleanType),
        ) { param ->
            val root = param.args.getOrNull(0) as? View ?: return@hookAfterConstructor
            val card = root.findViewById<View>(getResId("nn5", "id")) ?: return@hookAfterConstructor
            val hiddenIds = buildList {
                if (hideVip) add("no4") // 会员中心及其下方推广
                if (hideCash && hideCoin) {
                    add("nor")
                } else {
                    if (hideCash) addAll(listOf("now", "non"))
                    if (hideCoin) add("noo")
                }
                if (hideStreak) add("noc")
                if (hideVip && hideStreak) add("no7") // 上下两区的分隔线
            }.map { getResId(it, "id") }.filter { it != 0 }
            val identity = card.findViewById<View>(getResId("b4q", "id"))
            val cashTarget = if (hideCash) card.findViewById<View>(getResId("nor", "id")) else null

            fun apply() {
                for (id in hiddenIds) {
                    val child = card.findViewById<View>(id) ?: continue
                    if (child.visibility != View.GONE) child.visibility = View.GONE
                }
                cashTarget?.let {
                    it.isClickable = false
                    it.isFocusable = false
                }
                if (hideVip && hideStreak && identity != null && identity.height > 0) {
                    val params = card.layoutParams ?: return
                    val height = identity.bottom + 8.dp
                    if (height < card.height && params.height != height) {
                        params.height = height
                        card.layoutParams = params
                    }
                }
            }
            card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
            apply()
        }
        return if (installed) 1 else 0
    }
}
