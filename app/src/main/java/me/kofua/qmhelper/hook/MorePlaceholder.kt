package me.kofua.qmhelper.hook

import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.hookAround
import java.lang.reflect.Field

/**
 * Keeps the host adapter's positions stable when a completely hidden settings group leaves
 * only its header/footer spacer rows. The adapter was renamed from n0 to l0 in 7903, while
 * its list and holder contract stayed the same.
 */
internal object MorePlaceholder {
    private const val EMPTY = 0x514D48
    private const val HEADER = "blank space header"
    private const val FOOTER = "blank space footer"
    private const val GAP = "blank space"

    internal inline fun matches(position: Int, size: Int, title: (Int) -> Any?): Boolean {
        val i = position - 2
        if (i !in 0 until size) return false
        return when (title(i)) {
            HEADER -> i + 1 < size && title(i + 1) == FOOTER
            FOOTER -> i > 0 && title(i - 1) == HEADER
            GAP -> i >= 2 && title(i - 1) == FOOTER && title(i - 2) == HEADER
            else -> false
        }
    }

    internal fun adapterName(version: Int): String? = when (version) {
        7858 -> "com.tencent.qqmusic.fragment.morefeatures.n0"
        7903 -> "com.tencent.qqmusic.fragment.morefeatures.l0"
        else -> null
    }

    fun install(title: Field) {
        val adapterName = adapterName(HostProfile.hostVersionCode) ?: run {
            ModuleDiagnostics.event("morePlaceholder", "UNSUPPORTED_VERSION=${HostProfile.hostVersionCode}")
            return
        }
        runCatching {
            val adapter = classLoader.loadClass(adapterName)
            val spacer = classLoader.loadClass(adapter.name + "\$b")
                .getDeclaredConstructor(View::class.java).apply { isAccessible = true }
            val data = adapter.getDeclaredField("s").apply { isAccessible = true }
            if (!List::class.java.isAssignableFrom(data.type)) return
            val create = adapter.getDeclaredMethod("onCreateViewHolder", ViewGroup::class.java, Int::class.javaPrimitiveType)
            if (!create.returnType.isAssignableFrom(spacer.declaringClass)) return
            val bind = adapter.getDeclaredMethod("onBindViewHolder", create.returnType, Int::class.javaPrimitiveType)
            val type = adapter.getDeclaredMethod("getItemViewType", Int::class.javaPrimitiveType)
            val binding = ThreadLocal<Any>()

            // Install the factory first. Never expose a synthetic type without a matching holder.
            create.hookAround { chain ->
                if (chain.getArg(1) != EMPTY) return@hookAround chain.proceed()
                val parent = chain.getArg(0) as ViewGroup
                runCatching {
                    val view = View(parent.context).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    spacer.newInstance(view)
                }.getOrElse {
                    ModuleDiagnostics.incident("morePlaceholder", "CREATE_FAILED", it)
                    chain.proceed(arrayOf(parent, 3)) // host's own plain spacer
                }
            } ?: return
            // onBind counts types 0 and 2 to map adapter positions to model indices.
            bind.hookAround { chain ->
                val previous = binding.get()
                binding.set(chain.thisObject)
                try { chain.proceed() } finally {
                    if (previous == null) binding.remove() else binding.set(previous)
                }
            } ?: return
            type.hookAround { chain ->
                val original = chain.proceed()
                if (original != 0 || binding.get() === chain.thisObject) return@hookAround original
                runCatching {
                    val rows = data.get(chain.thisObject) as? List<*> ?: return@hookAround original
                    val position = chain.getArg(0) as Int
                    if (!matches(position, rows.size) { i -> rows[i]?.let { title.get(it) } }) return@hookAround original
                    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed(
                        "morePlaceholder", "adapter=$adapterName position=$position size=${rows.size}"
                    )
                    EMPTY
                }.getOrElse {
                    ModuleDiagnostics.incident("morePlaceholder", "LOOKUP_FAILED", it)
                    original
                }
            }
        }.onFailure { ModuleDiagnostics.incident("morePlaceholder", "UNSUPPORTED", it) }
    }
}
