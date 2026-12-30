package me.kofua.qmhelper.hook

import android.view.View
import android.widget.TextView
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.from
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.*

/** Installs setting and mine-page badge filters without owning settings-page composition. */
internal class SettingsBadgeHook(
    private val classLoader: ClassLoader,
    private val info: me.kofua.qmhelper.data.HookInfo,
    private val redDotsEnabled: () -> Boolean,
) {
    fun install(host: HostApi): Int = hookRedDots(host)

    private fun hookRedDots(host: HostApi): Int {
        val mineBadge = host.featureMethod(FeatureMethod.MINE_MESSAGE_BADGE_UPDATE)
        val mineInstalled = if (mineBadge != null && host.hookBefore(mineBadge) { call ->
                if (!redDotsEnabled()) return@hookBefore
                call.args[0] = 0
                call.args[1] = false
                ModuleDiagnostics.result("badge:mine", "CLEARED")
            }) 1 else 0
        val installed = listOf(FeatureMethod.SETTING_BADGE_BIND, FeatureMethod.MESSAGE_BADGE_BIND)
            .count { hookSettingBadges(host, it) }
        if (installed == 2) return installed + mineInstalled

        var count = installed + mineInstalled

        if (info.personalEntryView.update.name.isNotEmpty()) {
            val owner = info.personalEntryView.clazz.from(classLoader)
            if (host.hookAfter(host.methodOf(owner, info.personalEntryView.update)) { param ->
                    if (!redDotsEnabled()) return@hookAfter
                    runCatchingOrNull {
                        (param.thisObject?.getObjectFieldOrNull(info.personalEntryView.rightDescView.name) as? TextView)
                            ?.text = ""
                        (param.thisObject?.getObjectFieldOrNull(info.personalEntryView.redDotView.name) as? View)
                            ?.visibility = View.GONE
                    }
                }
            ) count++
        }

        if (info.settingFragment.settingList.name.isNotEmpty() && info.settingFragment.resume.name.isNotEmpty()
            && info.setting.redDotListener.name.isNotEmpty()) {
            val owner = info.settingFragment.clazz.from(classLoader)
            if (host.hookBefore(host.methodOf(owner, info.settingFragment.resume)) { param ->
                    if (!redDotsEnabled()) return@hookBefore
                    runCatchingOrNull {
                        (param.thisObject?.getObjectFieldOrNull(info.settingFragment.settingList.name) as? List<*>)
                            ?.forEach { entry -> entry?.setObjectField(info.setting.redDotListener.name, null) }
                    }
                }
            ) count++
        }
        reportSettingsBadgeCoverage(count - mineInstalled)
        return count
    }

    private fun hookSettingBadges(host: HostApi, target: FeatureMethod): Boolean {
        val key = "badge:${target.name}"
        val method = host.featureMethod(target) ?: run {
            ModuleDiagnostics.result(key, "NO_METHOD")
            return false
        }
        val fields = info.settingsBadgeFields[target].orEmpty().mapNotNull { name ->
            host.locator.field(method.declaringClass, name)?.takeIf { View::class.java.isAssignableFrom(it.type) }
        }
        if (fields.isEmpty()) {
            ModuleDiagnostics.result(key, "NO_FIELDS", true)
            return false
        }
        return host.hookAfter(method) { param ->
            if (!redDotsEnabled()) return@hookAfter ModuleDiagnostics.result(key, "DISABLED")
            val row = param.thisObject ?: return@hookAfter ModuleDiagnostics.result(key, "NO_ROW", true)
            val session = ModuleDiagnostics.sessionId()
            var valid = 0
            var hidden = 0
            fields.forEach { field ->
                val view = field.get(row) as? View ?: return@forEach
                valid++
                if (view.visibility == View.GONE) {
                    if (session != 0L) ModuleDiagnostics.checkHidden("settingEntries", view)
                    return@forEach
                }
                if (session != 0L) {
                    hidden++
                    view.postOnAnimation {
                        if (session == ModuleDiagnostics.sessionId() && view.isAttachedToWindow) {
                            val visible = view.visibility == View.VISIBLE
                            ModuleDiagnostics.result(key, if (visible) "VISIBLE_NEXT_FRAME" else "STILL_HIDDEN", visible)
                        }
                    }
                }
                view.visibility = View.GONE
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("settingEntries", view)
            }
            if (session != 0L) ModuleDiagnostics.result(key, "fields=${fields.size}/valid=$valid/hidden=$hidden", valid == 0)
        }
    }

}
