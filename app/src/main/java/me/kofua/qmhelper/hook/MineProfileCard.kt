package me.kofua.qmhelper.hook

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.children
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.findConstructorOrNull
import me.kofua.qmhelper.utils.findFieldOrNull
import me.kofua.qmhelper.utils.from
import me.kofua.qmhelper.utils.sPrefs
import java.lang.reflect.Field

internal object MineProfileCard {
    private const val VIP = "hide_mine_profile_vip"
    private const val CASH = "hide_mine_profile_cash"
    private const val COIN = "hide_mine_profile_coin"
    private const val STREAK = "hide_mine_profile_streak"
    private const val ART = "hide_mine_card_art"

    private val constructor by lazy {
        val owner = hookInfo.mineProfileCard.from(classLoader) ?: return@lazy null
        val booleanType = Boolean::class.javaPrimitiveType
        findConstructorOrNull(owner, View::class.java, booleanType, booleanType, booleanType, booleanType, booleanType)
    }

    // Read views from DexKit-located controller fields, not resource IDs.
    private class Controller(private val owner: Class<*>) {
        private fun viewField(name: String, type: Class<out View>) =
            owner.findFieldOrNull(name)?.takeIf { type.isAssignableFrom(it.type) }

        val membership = viewField("o", ViewGroup::class.java)
        val cashGroup = viewField("J", ViewGroup::class.java)
        val alternateCashGroup = viewField("M", ViewGroup::class.java)
        val cashText = viewField("j", TextView::class.java)
        val cashArrow = viewField("m", ImageView::class.java)
        val coinGroup = viewField("l", View::class.java)
    }

    private val controller by lazy { constructor?.declaringClass?.let(::Controller) }
    private val listenDaysName get() = hookInfo.hostClasses["listenDaysView"]
    private val identityTextName get() = hookInfo.hostClasses["identityTextView"]
    private val cornerArtName get() = hookInfo.hostClasses["cornerArtView"]
    private val mainArtName get() = hookInfo.hostClasses["mainArtView"]
    private val hasListenDays get() = !listenDaysName.isNullOrEmpty()
    private val hasArt get() = !cornerArtName.isNullOrEmpty()
    private var bindingInstalled: Boolean? = null

    fun supports(key: String): Boolean {
        val parts = controller ?: return false
        if (bindingInstalled == false || (parts.membership == null && parts.cashGroup == null)) return false
        return when (key) {
            VIP -> parts.membership != null
            CASH -> parts.cashGroup != null && parts.cashText != null
            COIN -> parts.cashGroup != null && parts.coinGroup != null
            STREAK -> hasListenDays
            ART -> hasArt
            else -> false
        }
    }

    fun install(host: HostApi): Int {
        val constructor = constructor ?: return 0
        val parts = controller ?: return 0
        fun selected(key: String) = sPrefs.getBoolean(key, key == ART) && supports(key)
        val installed = host.hookAfterConstructor(constructor.declaringClass, constructor.parameterTypes) { param ->
            val hideVip = selected(VIP)
            val hideCash = selected(CASH)
            val hideCoin = selected(COIN)
            val hideStreak = selected(STREAK)
            val hideArt = selected(ART)
            if (!hideVip && !hideCash && !hideCoin && !hideStreak && !hideArt) return@hookAfterConstructor
            val instance = param.thisObject ?: return@hookAfterConstructor
            val vip = parts.membership.view(instance)
            val cash = parts.cashGroup.view(instance) as? ViewGroup
            val card = sequenceOf(vip, cash).mapNotNull { it?.parent as? ViewGroup }.firstOrNull { candidate ->
                candidate.children.any { it.javaClass.name == cornerArtName } ||
                    candidate.children.filterIsInstance<ViewGroup>().any { child ->
                        child.children.any { it.javaClass.name == identityTextName }
                    }
            } ?: return@hookAfterConstructor

            val identity = if (hideVip && hideStreak) card.children.filterIsInstance<ViewGroup>()
                .singleOrNull { group -> group.children.any { it.javaClass.name == identityTextName } } else null
            val streak = if (hideVip || hideStreak) card.descendants().singleOrNull { it.javaClass.name == listenDaysName }
                ?.directChildOf(card) else null
            val divider = if (hideVip && hideStreak) card.children.filterIsInstance<ImageView>()
                .singleOrNull { it.layoutParams?.height == 2.dp } else null
                val art = if (hideArt) card.descendants().filterIsInstance<ImageView>().filter {
                it.javaClass.name == cornerArtName || (!mainArtName.isNullOrEmpty() && it.javaClass.name.startsWith(mainArtName!!))
            }.toList() else emptyList()

            fun apply() {
                if (hideVip && vip != null) {
                    // The remaining streak control is vertically constrained to this row.
                    val hidden = if (!hideStreak && streak?.visibility == View.VISIBLE) View.INVISIBLE else View.GONE
                    if (vip.visibility != hidden) vip.visibility = hidden
                }
                if (hideStreak) streak.gone()
                divider.gone()
                if (hideCash || hideCoin) applyCashAndCoins(instance, parts, card, cash, hideCash, hideCoin)
                for (image in art) {
                    if (image.imageAlpha != 0) image.imageAlpha = 0
                }
                if (identity != null && identity.height > 0) {
                    val height = identity.bottom + 8.dp
                    val params = card.layoutParams
                    if (params != null && height < card.height && params.height != height) {
                        params.height = height
                        card.layoutParams = params
                    }
                }
            }

            card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
            apply()
        }
        bindingInstalled = installed
        if (installed) Log.done("我的页：已接管个人卡片")
        return if (installed) 1 else 0
    }

    private fun applyCashAndCoins(
        instance: Any, parts: Controller, card: ViewGroup, cash: ViewGroup?, hideCash: Boolean, hideCoin: Boolean,
    ) {
        val alternate = parts.alternateCashGroup.view(instance)?.takeIf { it.parent === card }
        if (hideCash && hideCoin) {
            cash.gone()
            alternate.gone()
            return
        }
        if (hideCoin) parts.coinGroup.view(instance)?.takeIf { it.parent === cash }.gone()
        if (!hideCash) return

        cash?.children?.filterIsInstance<TextView>()?.singleOrNull().gone()
        parts.cashText.view(instance)?.takeIf { it.parent === cash || it.parent === alternate }.gone()
        parts.cashArrow.view(instance)?.takeIf { it.parent === cash }.gone()
        for (group in listOfNotNull(cash, alternate)) {
            group.isClickable = false
            group.isFocusable = false
        }
    }

    private fun Field?.view(instance: Any) = this?.get(instance) as? View

    private fun View?.gone() {
        if (this != null && visibility != View.GONE) {
            visibility = View.GONE
            if (me.kofua.qmhelper.utils.ModuleDiagnostics.isRecording())
                me.kofua.qmhelper.utils.ModuleDiagnostics.checkHidden("mineProfile", this)
        }
    }

    private fun ViewGroup.descendants(): Sequence<View> = children.flatMap { child ->
        if (child is ViewGroup) sequenceOf(child) + child.descendants() else sequenceOf(child)
    }

    private fun View.directChildOf(root: ViewGroup): View? {
        var child = this
        while (child.parent !== root) child = child.parent as? View ?: return null
        return child
    }
}
