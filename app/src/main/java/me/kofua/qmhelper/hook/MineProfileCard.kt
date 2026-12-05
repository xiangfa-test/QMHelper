package me.kofua.qmhelper.hook

import android.view.View
import android.widget.ImageView
import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.findConstructorOrNull
import me.kofua.qmhelper.utils.getResId
import me.kofua.qmhelper.utils.sPrefs

internal object MineProfileCard {
    private const val VIP = "hide_mine_profile_vip"
    private const val CASH = "hide_mine_profile_cash"
    private const val COIN = "hide_mine_profile_coin"
    private const val STREAK = "hide_mine_profile_streak"
    private const val ART = "hide_mine_card_art"

    private val sectionViews = mapOf(
        VIP to listOf("no4"),
        CASH to listOf("now", "non"),
        COIN to listOf("noo"),
        STREAK to listOf("noc"),
        ART to listOf("nn_", "nn9"),
    )
    private val constructor by lazy {
        val owner = hookInfo.mineProfileCard.from(classLoader) ?: return@lazy null
        val booleanType = Boolean::class.javaPrimitiveType
        findConstructorOrNull(owner, View::class.java, booleanType, booleanType, booleanType, booleanType, booleanType)
    }
    private val layoutIds by lazy {
        (sectionViews.values.flatten() + listOf("nn5", "nor", "no7", "b4q"))
            .associateWith { getResId(it, "id") }
    }
    private var bindingInstalled: Boolean? = null

    fun supports(key: String): Boolean = bindingInstalled != false && constructor != null &&
        layoutIds.getValue("nn5") != 0 && sectionViews[key].orEmpty().any { layoutIds.getValue(it) != 0 }

    fun install(host: HostApi): Int {
        val constructor = constructor ?: return 0
        fun selected(key: String) = sPrefs.getBoolean(key, key == ART) && supports(key)
        val hideVip = selected(VIP)
        val hideCash = selected(CASH)
        val hideCoin = selected(COIN)
        val hideStreak = selected(STREAK)
        val hideBackgroundArt = selected(ART)
        if (!hideVip && !hideCash && !hideCoin && !hideStreak && !hideBackgroundArt) return 0

        val hiddenIds = buildList {
            if (hideVip) addAll(sectionViews.getValue(VIP))
            if (hideCash) addAll(sectionViews.getValue(CASH))
            if (hideCoin) addAll(sectionViews.getValue(COIN))
            if (hideCash && hideCoin) add("nor")
            if (hideStreak) addAll(sectionViews.getValue(STREAK))
            if (hideVip && hideStreak) add("no7")
        }.map(layoutIds::getValue).filter { it != 0 }

        val installed = host.hookAfterConstructor(constructor.declaringClass, constructor.parameterTypes) { param ->
            val root = param.args.getOrNull(0) as? View ?: return@hookAfterConstructor
            val card = root.findViewById<View>(layoutIds.getValue("nn5")) ?: return@hookAfterConstructor
            val identity = card.findViewById<View>(layoutIds.getValue("b4q"))
            val cashTarget = if (hideCash) card.findViewById<View>(layoutIds.getValue("nor")) else null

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
                if (hideBackgroundArt) hideCardArt(card)
            }
            card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
            apply()
        }
        bindingInstalled = installed
        if (installed) Log.done("我的页：已接管个人卡片")
        return if (installed) 1 else 0
    }
    /**
     * 隐藏卡片里的大张装扮背景图（水印）与角落装饰，只保留底色。
     */
    private fun hideCardArt(card: View) {
        for (id in sectionViews.getValue(ART)) {
            val view = card.findViewById<View>(layoutIds.getValue(id)) ?: continue
            if (view is ImageView) view.setImageDrawable(null) else view.visibility = View.GONE
        }
    }
}
