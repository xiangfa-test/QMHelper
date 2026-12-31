package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.data.method
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import me.kofua.qmhelper.utils.ModuleDiagnostics

private const val DESKTOP_HEADER = QQ + "ui.desktopheader.BaseDesktopHeaderNew"
private const val FREE_MODE_HEADER = "[showFreeModeView] from="
private const val FREE_MODE_VIEW = QQ + "business.ad.freemode.view.FreeModeTimeView"
private const val HOME_REFRESH_AD = "triggerFakeRefreshForBgAd"
private const val HOME_REFRESH_ON_SHOW = "[onShow]:needRefreshOnShow:"
private const val HOME_REFRESH_EVENT = "recommend quality free trial changed"
private const val CARD_LIST_MARKER = "CardList(["
private const val TAB_MODEL = "TabSettingItem(content="

internal val homeAnchors = listOf(
    FREE_MODE_HEADER, HOME_REFRESH_AD, HOME_REFRESH_ON_SHOW, HOME_REFRESH_EVENT, CARD_LIST_MARKER,
    TAB_MODEL, "lm",
)

internal fun FeatureHookDiscovery.resolveMineBadges(info: HookInfo) {
    val holders = QQ + "modular.module.musichall.views.viewholders."
    val classic = dex.classData(holders + "v13.MyMusicUserInfoViewHolder20th")
    val modern = dex.classData(holders + "v21.MyMusicUserInfoViewHolder21st")
    fun MethodData.isMeasure() = name == "measureIconListViewHeight" &&
        signature("kotlin.Triple", "int", LIST) && "SCENE_TYPE_MY_MUSIC_TAB" in usingStrings

    // 21stV2 继承 20th 的测量方法。仅使用“我的”页专用入口。
    info.record(MINE_ICONS_MEASURE_20, classic?.methods?.unique { isMeasure() })
    info.record(MINE_ICONS_MEASURE_21, modern?.methods?.unique { isMeasure() })

    // 点击分流与曝光统计都区分勋章，会员判断另有绿钻标识 lm。不要按列表顺序推断。
    val click = classic?.methods?.unique {
        name == "report21stV2IdentityIconClick" && paramTypeNames.size == 2 &&
            paramTypeNames.first() == VIEW && paramTypeNames.last().startsWith(QQ + "ui.commercial.")
    } ?: return
    val model = click.paramTypeNames.last()
    val checks = click.invokes.filter { it.declaredClassName == model && it.signature("boolean") }
        .distinctBy { it.descriptor }
    if (checks.size != 2) return
    val vipDescriptor = anchor("lm") {
        declaredClassName == model && signature("boolean")
    }?.descriptor ?: return
    val vip = checks.unique { descriptor == vipDescriptor } ?: return
    info.record(MINE_ICON_VIP, vip)
    val bind = classic.methods.unique { name == "setIconListData" && signature("void", LIST, LIST, "boolean") }
    info.record(MINE_ICON_MEDAL, checks.unique {
        descriptor != vip.descriptor && bind?.invokes?.any { it.descriptor == descriptor } == true
    })
}

internal fun FeatureHookDiscovery.resolveHomeEarning(info: HookInfo) {
    val header = dex.classData(DESKTOP_HEADER) ?: return
    val legacyEarningNames = dex.classesInPackage(QQ + "business.ad.vipearningmode")
        .filter { data ->
            !data.name.contains("$") && data.simpleName.contains("VipEarningModeEntrance", ignoreCase = true)
        }
        .map { it.name }
        .toSet()
    val init = header.methods.unique {
        if (!signature("void", "int", "boolean")) return@unique false
        val calls = invokes
        calls.any {
            it.declaredClassName == "android.view.ViewStub" && it.name == "inflate" && it.signature(VIEW)
        } && calls.count {
            it.declaredClassName in legacyEarningNames &&
                it.name == "setFakeView" && it.signature("void", "boolean")
        } >= 1
    }
    info.record(HOME_EARNING_INIT, init)

    // 7903 added a second path. HomeEarningController creates a HomeEarningView
    // directly and adds it to the header slot after the legacy ViewStub path.
    // Locate both classes through their host package and call relationship so
    // the hook does not depend on their obfuscated runtime names.
    val desktopClasses = dex.classesInPackage(QQ + "ui.desktopheader")
    val earningView = desktopClasses.firstOrNull { data ->
        !data.name.contains("$") && data.simpleName.contains("HomeEarningView", ignoreCase = true)
    }
    earningView?.let { info.hostClasses["homeEarningView"] = it.name }
    val controller = desktopClasses.firstOrNull { data ->
        !data.name.contains("$") && data.methods.any { method ->
            method.signature("boolean", "boolean") && method.invokes.any { call ->
                earningView != null && call.declaredClassName == earningView.name
            }
        }
    } ?: desktopClasses.firstOrNull { data ->
        !data.name.contains("$") && data.simpleName.contains("HomeEarningController", ignoreCase = true)
    }
    val update = controller?.methods?.unique {
        signature("boolean", "boolean") &&
            (earningView == null || invokes.any { it.declaredClassName == earningView.name })
    }
    info.record(HOME_EARNING_UPDATE, update)
    controller?.let { info.hostClasses["homeEarningController"] = it.name }
    if (earningView != null || controller != null) {
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=homeEarningModern source=dexkit view=${earningView?.name.orEmpty()} " +
                "controller=${controller?.name.orEmpty()} update=${update?.descriptor.orEmpty()}",
        )
    }

    legacyEarningNames.firstOrNull { it.endsWith("VipEarningModeEntranceView") }
        ?.let { info.hostClasses["homeEarningLegacyView"] = it }
    legacyEarningNames.firstOrNull { it.endsWith("VipEarningModeEntrancePagView") }
        ?.let { info.hostClasses["homeEarningLegacyPagView"] = it }
}

internal fun FeatureHookDiscovery.resolveDesktopFreeEntry(info: HookInfo) {
    val update = anchor(FREE_MODE_HEADER) {
        belongsTo("ui.desktopheader.") && signature("void", "int", "boolean")
    } ?: return
    val view = update.invokes.unique {
        declaredClassName == update.declaredClassName && signature(FREE_MODE_VIEW)
    } ?: return
    val refresh = update.invokes.unique {
        declaredClassName == FREE_MODE_VIEW && signature("void") &&
            invokes.any { it.name == "setVisibility" && it.signature("void", "int") }
    } ?: return
    info.record(DESKTOP_FREE_ENTRY_UPDATE, update)
    info.record(DESKTOP_FREE_ENTRY_VIEW, view)
    info.record(DESKTOP_FREE_ENTRY_REFRESH, refresh)
}

internal fun FeatureHookDiscovery.resolveHomeRefresh(info: HookInfo) {
    info.record(HOME_AD_REFRESH, anchor(HOME_REFRESH_AD) {
        signature("void") && belongsTo("modular.module.musichall.frames.")
    })
    val shown = anchor(HOME_REFRESH_ON_SHOW) { belongsTo("modular.module.musichall.frames.") }
    val radio = shown?.invokes?.unique {
        signature("void") && declaredClassName == shown.declaredClassName && invokes.any {
            it.declaredClassName == "androidx.recyclerview.widget.RecyclerView" && it.name == "smoothScrollToPosition"
        }
    }
    val pending = radio?.usingFields.orEmpty().filter {
        it.usingType == FieldUsingType.Write &&
            it.field.declaredClassName == radio?.declaredClassName && it.field.typeName == "boolean"
    }.map { it.field }.distinctBy { it.descriptor }.singleOrNull()
    if (radio != null && pending != null) {
        info.record(HOME_RADIO_REFRESH, radio)
        info.homeRadioRefreshPending = pending.name
    }
    val event = anchor(HOME_REFRESH_EVENT) {
        returnTypeName == "void" && paramCount == 1 && belongsTo("modular.module.musichall.frames.")
    }
    val messageType = event?.invokes?.unique {
        signature("int") && declaredClassName == event.paramTypeNames.single()
    }
    if (event != null && messageType != null) {
        info.record(HOME_SEARCH_REFRESH_EVENT, event)
        info.record(HOME_REFRESH_MESSAGE_TYPE, messageType)
    }
}

internal fun FeatureHookDiscovery.resolveFortune(info: HookInfo) {
    val cardList = anchor(CARD_LIST_MARKER) {
        signature(STRING) && belongsTo("modular.module.musichall.beans.")
    }?.declaredClass ?: return
    val holder = dex.classData(QQ + "modular.module.musichall.views.viewholders.cell.BlockListViewHolder")
    val bind = holder?.methods?.unique {
        if (name != "onBindViewHolder" || returnTypeName != "void" || paramCount != 5) return@unique false
        val model = paramTypeNames.first()
        paramTypeNames == listOf(model, "int", "int", model, model)
    }
    val children = cardList.methods.unique { name == "getChildModels" && signature(LIST) }
    val copy = cardList.methods.unique { signature(cardList.name, cardList.name, "boolean") }
    val card = dex.classData(CARD)
    val style = card?.methods?.unique { name == "getStyle" && signature("int") }
    val extra = card?.methods?.unique { name == "getMiscellany" && signature(STRING, STRING) }
    if (bind == null || children == null || copy == null || style == null || extra == null) return
    info.record(FORTUNE_BIND, bind)
    info.record(FORTUNE_CHILDREN, children)
    info.record(FORTUNE_COPY, copy)
    info.record(FORTUNE_STYLE, style)
    info.record(FORTUNE_EXTRA, extra)
}

internal fun FeatureHookDiscovery.resolveHomeTabs(info: HookInfo) {
    val describe = anchor(TAB_MODEL) {
        name == "toString" && signature(STRING) && belongsTo("fragment.mainpage.data.") &&
            listOf(", tabId=", ", tabType=", ", nativeLoadId=").all(usingStrings::contains)
    } ?: return
    val ownFields = describe.usingFields.map { it.field }
        .filter { it.declaredClassName == describe.declaredClassName }
        .distinctBy { it.descriptor }
    val fields = ownFields.take(4)
    if (fields.map { it.typeName } != listOf(STRING, STRING, "int", "int")) return

    val model = describe.declaredClass ?: return
    fun getter(index: Int): MethodData? = model.methods.unique {
        val field = fields[index]
        signature(field.typeName) && usingFields.map { it.field.descriptor }.distinct() == listOf(field.descriptor)
    }

    val home = dex.classData(QQ + "business.timeline.ui.HomePageFragment") ?: return
    val add = home.methods.unique { signature("boolean", model.name) } ?: return
    val id = getter(1) ?: return
    info.homeTopTab.clazz = clazz { name = add.declaredClassName }
    info.homeTopTab.addTab = dataMethod(add)
    info.homeTopTab.tabId = dataMethod(id)
    getter(0)?.let { info.homeTopTab.title = dataMethod(it) }
    getter(3)?.let { info.homeTopTab.nativeId = dataMethod(it) }
}

private fun dataMethod(target: MethodData) = method {
    name = target.name
    paramTypes = target.paramTypeNames.toTypedArray()
}
