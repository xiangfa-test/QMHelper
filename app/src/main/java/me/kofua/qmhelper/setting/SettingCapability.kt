package me.kofua.qmhelper.setting

import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.data.ClassInfo
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.Method
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.AdCgiDump
import me.kofua.qmhelper.utils.ModuleDiagnostics

/** Shared low-level capability checks used by settings compatibility decisions. */
internal class SettingCapability(private val host: HostApi) {

    private inline fun checkTarget(target: String, check: () -> Boolean): Boolean =
        runCatching(check).getOrElse { error ->
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.changed(
                    "settingCapability:$target",
                    "${error.javaClass.simpleName}: ${error.message.orEmpty().take(240)}",
                )
            }
            false
        }

    fun check(target: String, check: () -> Boolean) = checkTarget(target, check)

    fun has(info: ClassInfo, target: Method) =
        target.name.isNotEmpty() && checkTarget(target.name) {
            host.methodOf(info.clazz.from(classLoader), target) != null
        }

    fun has(target: FeatureMethod) = checkTarget(target.name) { host.featureMethod(target) != null }

    fun any(vararg targets: FeatureMethod) = targets.any(::has)

    fun all(vararg targets: FeatureMethod) = targets.all(::has)

    fun <T : BaseHook> supported(hook: T, probe: T.() -> Boolean) =
        FeatureAvailability.supports(hook.feature) { hook.probe() }

    fun cgi() = supported(CgiHook) { has(hookInfo.jsonRespParser, hookInfo.jsonRespParser.parseModuleItem) }
}
