package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import org.luckypray.dexkit.result.FieldUsingType

internal const val EARNING = "show EARNING_MODE entrance,type ="
internal const val SKIN_UPDATE = "updateTopRecordStyleDefinedSettingButtonVisible true"
internal const val SHARE_GUIDE = "showShareGuide: isHit = "
internal const val VIDEO_SWIPE = "[isCanSlideToVideoPage]"
internal const val LIGHT_EFFECT_KEY = "KEY_GLOBAL_LIGHT_EFFECT_SWITCH"
private const val LIVE_DATA = "androidx.lifecycle.LiveData"
private const val MUTABLE_LIVE_DATA = "androidx.lifecycle.MutableLiveData"

internal fun FeatureHookDiscovery.resolvePlayer(info: HookInfo) {
    info.record(PLAYER_SHARE_GUIDE, anchor(SHARE_GUIDE) {
        belongsTo("business.playernew.view.") && signature("void", "int")
    })
    info.record(PLAYER_EARNING, anchor(EARNING) { signature("boolean", "int") })
    val update = anchor(SKIN_UPDATE) {
        belongsTo("business.playernew.view.") && (signature("void") || signature("void", "boolean"))
    }
    if (update != null) {
        val bind = update.declaredClass?.methods?.unique { signature("void") && "onBind" in usingStrings }
        val shared = bind?.invokes.orEmpty().mapTo(mutableSetOf()) { it.descriptor }
        val view = update.invokes.unique {
            declaredClassName == update.declaredClassName && signature(VIEW) && descriptor in shared
        }
        if (view != null) {
            info.record(PLAYER_SKIN_VIEW, view)
            info.record(PLAYER_SKIN_GUIDE, update.invokes.unique {
                declaredClassName == update.declaredClassName && signature(QQ + "pag.QQMusicPAGView") &&
                    descriptor in shared
            })
            info.record(PLAYER_SKIN_UPDATE, update)
            info.record(PLAYER_SKIN_BIND, bind)
        }
    }

    val label = dex.classData(QQ + "business.currentlisten.model.SongLabel")
    val canShow = label?.methods?.unique { name == "getShow" && signature("int") }
    info.record(CURRENT_LISTEN, canShow?.callers?.unique {
        signature("boolean", SONG) && belongsTo("business.currentlisten.")
    })
}

internal fun FeatureHookDiscovery.resolveVideoSwipe(info: HookInfo) {
    val refresh = anchor(VIDEO_SWIPE) {
        belongsTo("business.playernew.view.musicvideomode.") &&
            signature("void") && invokes.any { it.name == "setScrollable" && it.signature("void", "boolean") }
    } ?: return
    val reader = refresh.invokes.unique {
        belongsTo("business.playernew.viewmodel.") && signature(LIVE_DATA)
    } ?: return
    val implementations = dex.implementations(reader.declaredClassName, QQ + "business.playernew.viewmodel")
    val publisher = implementations.asSequence().flatMap { model ->
        val read = model.methods.unique { name == reader.name && signature(LIVE_DATA) }
            ?: return@flatMap emptySequence()
        val exposed = read.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == model.name && it.typeName == LIVE_DATA
        } ?: return@flatMap emptySequence()
        // The constructor stores the same MutableLiveData in two adjacent fields.
        val sources = model.methods.asSequence().filter { it.isConstructor }.flatMap { ctor ->
            ctor.usingFields.asSequence().filter { it.usingType == FieldUsingType.Write }
                .map { it.field }.zipWithNext().filter { (source, publicView) ->
                    source.declaredClassName == model.name && source.typeName == MUTABLE_LIVE_DATA &&
                        publicView.descriptor == exposed.descriptor
                }.map { it.first.descriptor }
        }.distinct().toSet()
        model.methods.asSequence().filter { update ->
            update.signature("void", "boolean") &&
                update.usingFields.any { it.field.descriptor in sources } &&
                update.invokes.any {
                    it.declaredClassName == MUTABLE_LIVE_DATA && it.name == "postValue"
                }
        }
    }.distinctBy { it.descriptor }.singleOrNull()
    info.record(VIDEO_SWIPE_UPDATE, publisher)
}

internal fun FeatureHookDiscovery.resolveLightEffect(info: HookInfo) {
    val readEffect = anchor(LIGHT_EFFECT_KEY) { belongsTo("business.playernew.fxeffect.") && signature("boolean") }
        ?: return
    val writeEffect = anchor(LIGHT_EFFECT_KEY) {
        declaredClassName == readEffect.declaredClassName && signature("void", "boolean")
    } ?: return
    val read = readEffect.invokes.unique {
        belongsTo("sharedfileaccessor.") && signature("boolean", STRING, "boolean")
    } ?: return
    val write = writeEffect.invokes.unique {
        declaredClassName == read.declaredClassName && signature("void", STRING, "boolean")
    } ?: return
    val store = readEffect.invokes.unique {
        declaredClassName == read.declaredClassName && signature(read.declaredClassName) &&
            writeEffect.invokes.any { candidate -> candidate.descriptor == descriptor }
    } ?: return
    info.record(LIGHT_EFFECT_STORE, store)
    info.record(LIGHT_EFFECT_READ, read)
    info.record(LIGHT_EFFECT_WRITE, write)
}
