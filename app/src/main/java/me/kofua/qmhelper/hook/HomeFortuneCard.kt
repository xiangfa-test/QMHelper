package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** 过滤首页横排中的运势牌，保留其他身份卡和推荐。 */
internal object HomeFortuneCard {
    const val PREF_HIDE_FORTUNE = "hide_home_fortune_card"
    private const val IDENTITY_V20 = 203
    private const val IDENTITY_V21 = 232
    private const val FORTUNE_TYPE = "5"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.PROMO_HOST_VERSION

    fun install(host: HostApi): Int {
        if (!isSupported()) return 0
        val children = host.method(QmLocators.cardListChildren) ?: return 0
        val copyList = host.method(QmLocators.copyCardList) ?: return 0
        val style = host.method(QmLocators.cardStyle) ?: return 0
        val extra = host.method(QmLocators.cardExtra) ?: return 0
        val listClass = children.declaringClass
        val cardClass = style.declaringClass
        val newList = runCatching { listClass.getConstructor() }
            .onFailure { Log.w("首页：无法复制推荐横排模型") }
            .getOrNull() ?: return 0
        val prefs = sPrefs
        val logged = AtomicBoolean(false)

        fun isFortune(card: Any?): Boolean {
            if (!cardClass.isInstance(card)) return false
            val cardStyle = style.invoke(card)
            return (cardStyle == IDENTITY_V20 || cardStyle == IDENTITY_V21) &&
                extra.invoke(card, "id_type") == FORTUNE_TYPE
        }

        return if (host.hookBefore(QmLocators.fortuneRowBind) { param ->
            if (!prefs.getBoolean(PREF_HIDE_FORTUNE, true)) return@hookBefore
            val row = param.args.firstOrNull()
            if (!listClass.isInstance(row)) return@hookBefore
            val cards = children.invoke(row) as? List<*> ?: return@hookBefore
            val firstFortune = cards.indexOfFirst(::isFortune)
            if (firstFortune < 0) return@hookBefore

            // 只替换这次绑定的模型，宿主缓存和同一横排的其他卡片保留。
            val copy = copyList.invoke(newList.newInstance(), row, true) ?: return@hookBefore
            @Suppress("UNCHECKED_CAST")
            val copyCards = children.invoke(copy) as? MutableList<Any?> ?: return@hookBefore
            copyCards.addAll(cards.subList(0, firstFortune))
            for (index in firstFortune + 1 until cards.size) {
                val card = cards[index]
                if (!isFortune(card)) copyCards.add(card)
            }
            param.args[0] = copy
            if (logged.compareAndSet(false, true)) Log.done("首页：已隐藏运势牌")
        }) 1 else 0
    }
}
