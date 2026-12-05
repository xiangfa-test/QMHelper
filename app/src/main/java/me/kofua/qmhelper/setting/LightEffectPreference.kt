package me.kofua.qmhelper.setting

import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class LightEffectPreference private constructor(
    private val store: Any,
    private val read: Method,
    private val write: Method,
) {
    fun isDisabled(): Boolean = !(read.invoke(store, KEY, true) as Boolean)

    fun setDisabled(disabled: Boolean) {
        write.invoke(store, KEY, !disabled)
    }

    companion object {
        private const val KEY = "KEY_GLOBAL_LIGHT_EFFECT_SWITCH"

        fun connect(): LightEffectPreference? = runCatching {
            val host = HostApi(classLoader)
            val singleton = host.featureMethod(FeatureMethod.LIGHT_EFFECT_STORE)
                ?.takeIf { Modifier.isStatic(it.modifiers) } ?: return null
            val read = host.featureMethod(FeatureMethod.LIGHT_EFFECT_READ) ?: return null
            val write = host.featureMethod(FeatureMethod.LIGHT_EFFECT_WRITE) ?: return null
            val store = singleton.invoke(null) ?: return null
            LightEffectPreference(store, read, write).also { it.isDisabled() }
        }.onFailure { Log.w("律动光效：无法连接宿主偏好 ${it.message}") }.getOrNull()
    }
}
