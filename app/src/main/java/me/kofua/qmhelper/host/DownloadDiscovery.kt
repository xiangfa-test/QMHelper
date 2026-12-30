package me.kofua.qmhelper.host

import android.app.*
import android.view.*
import android.widget.*
import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.paramTypes
import me.kofua.qmhelper.utils.*
import java.lang.Class as JavaClass
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Focused host discovery for one business domain. */
internal class DownloadDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolveDownloadHooks()
    private fun HookInfo.resolveDownloadHooks() {
        val candidates = dexHelper.classesInPackage("com.tencent.qqmusic.business.musicdownload")
        val taskMatches = candidates.asSequence().mapNotNull { data ->
            val getter = data.methods.singleOrNull { method ->
                method.name == "getFilePath" && method.paramTypeNames.isEmpty() &&
                    method.returnTypeName == "java.lang.String"
            } ?: return@mapNotNull null
            data to getter
        }.toList()
        val task = taskMatches.singleOrNull() ?: run {
            ModuleDiagnostics.event(
                "dexkitDiscovery",
                "role=downloadTask source=dexkit candidates=${taskMatches.size} result=MISS",
            )
            Log.w("下载回调：DexKit 未找到唯一任务类，候选=${taskMatches.size}")
            return
        }
        downloadHooks.task = clazz { name = task.first.name }
        downloadHooks.pathGetter = method {
            name = task.second.name
            paramTypes = task.second.paramTypeNames.toTypedArray()
        }

        val listenerMatches = candidates.asSequence().mapNotNull { data ->
            val finish = data.methods.singleOrNull { method ->
                method.name == "onFinish" && method.paramTypeNames.size == 1 &&
                    method.returnTypeName == "void"
            } ?: return@mapNotNull null
            data to finish
        }.toList()
        val listener = listenerMatches.singleOrNull()
        if (listener != null) {
            downloadHooks.listener = clazz { name = listener.first.name }
            downloadHooks.listenerFinish = method {
                name = listener.second.name
                paramTypes = listener.second.paramTypeNames.toTypedArray()
            }
        }

        val managerMatches = candidates.asSequence().mapNotNull { data ->
            val handle = data.methods.singleOrNull { method ->
                method.paramTypeNames.size == 1 && method.paramTypeNames.single() == task.first.name
            } ?: return@mapNotNull null
            data to handle
        }.toList()
        val manager = managerMatches.singleOrNull()
        if (manager != null) {
            downloadHooks.manager = clazz { name = manager.first.name }
            downloadHooks.managerHandle = method {
                name = manager.second.name
                paramTypes = manager.second.paramTypeNames.toTypedArray()
            }
        }
        if (listener == null) Log.w("下载回调：未找到唯一 onFinish 类，候选=${listenerMatches.size}")
        if (manager == null) Log.w("下载回调：未找到唯一任务处理类，候选=${managerMatches.size}")
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=downloadCallbacks source=dexkit task=${task.first.name} " +
                "listener=${listener?.first?.name.orEmpty()} listenerCandidates=${listenerMatches.size} " +
                "manager=${manager?.first?.name.orEmpty()} managerCandidates=${managerMatches.size}",
        )
        Log.d("下载回调：DexKit 定位 task=${task.first.name} listener=${listener?.first?.name} manager=${manager?.first?.name}")
    }

}
