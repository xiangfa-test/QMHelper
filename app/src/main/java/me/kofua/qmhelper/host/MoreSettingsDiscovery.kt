package me.kofua.qmhelper.host

import android.view.View
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.MoreSettingsAdapter
import me.kofua.qmhelper.data.field
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import java.util.List

/** Locates the MoreFeatures settings adapter independently of its obfuscated class name. */
internal class MoreSettingsDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) {
        val candidates = dexHelper.recyclerAdapters("com.tencent.qqmusic.fragment.morefeatures")
            .mapNotNull { data -> runCatching { data.getInstance(classLoader) }.getOrNull() }
            .filter(::hasContract)
            .distinct()
        ModuleDiagnostics.event("dexkitDiscovery", "role=moreSettingsAdapter candidates=${candidates.size}")
        val adapter = candidates.singleOrNull() ?: candidates.firstOrNull { it.name.endsWith(".l0") }
            ?: candidates.firstOrNull { it.name.endsWith(".n0") }
            ?: run {
                ModuleDiagnostics.event("dexkitDiscovery", "role=moreSettingsAdapter result=MISS")
                Log.w("更多页轻量占位：DexKit 未找到唯一 RecyclerView 适配器（候选=${candidates.size}）")
                return
            }
        val list = adapter.declaredFields.firstOrNull { List::class.java.isAssignableFrom(it.type) }
            ?: run {
                ModuleDiagnostics.event("dexkitDiscovery", "role=moreSettingsAdapter result=MISS reason=listField adapter=${adapter.name}")
                Log.w("更多页轻量占位：${adapter.name} 未找到 List 字段")
                return
            }
        val holder = adapter.declaredClasses.firstOrNull { it.simpleName == "b" && isHolder(it) }
            ?: adapter.declaredClasses.firstOrNull(::isHolder)
            ?: run {
                ModuleDiagnostics.event("dexkitDiscovery", "role=moreSettingsAdapter result=MISS reason=holder adapter=${adapter.name}")
                Log.w("更多页轻量占位：${adapter.name} 未找到占位 ViewHolder")
                return
            }
        info.moreSettingsAdapter = MoreSettingsAdapter().apply {
            clazz = clazz { name = adapter.name }
            this.list = field { name = list.name }
            spacerHolder = clazz { name = holder.name }
        }
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=moreSettingsAdapter source=dexkit selected=${adapter.name} list=${list.name} holder=${holder.name}",
        )
        Log.d("更多页轻量占位：DexKit 定位 ${adapter.name} list=${list.name} holder=${holder.name}")
    }

    private fun hasContract(adapter: Class<*>): Boolean =
        adapter.superclass?.name == "androidx.recyclerview.widget.RecyclerView\$Adapter" &&
            adapter.declaredFields.any { List::class.java.isAssignableFrom(it.type) } &&
            adapter.declaredMethods.any { it.name == "getItemCount" && it.parameterCount == 0 } &&
            adapter.declaredMethods.any { it.name == "getItemViewType" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) }

    private fun isHolder(type: Class<*>): Boolean =
        runCatching {
            val holder = Class.forName("androidx.recyclerview.widget.RecyclerView\$ViewHolder", false, classLoader)
            holder.isAssignableFrom(type)
        }.getOrDefault(false) &&
            runCatching { type.getDeclaredConstructor(View::class.java) }.isSuccess
}
