package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.EKeyStore

/**
 * 采集宿主的 eKey，交给 [EKeyStore] 保管。
 *
 * 三个采集点（锚点见 [QmLocators]）：
 *  - `EKeyDecryptor.<init>(String eKey)` —— 当前曲目用到的 key；
 *  - `EKeyDecryptor$a#a(src, dest, eKey)` —— 文件路径与 key 的对应关系；
 *  - `AudioStreamFileEKeyTable#query/insertOrUpdate` —— 宿主自己的锁定表。
 *
 * 只挂方法/构造器，**不读宿主的静态字段**：一读就会触发 `EKeyDecryptor.<clinit>`，
 * 而那个初始化依赖 native 环境，提前触发会直接抛异常。
 */
object EKeyHook : HostFeatureHook("EKeyHook") {

    override fun install(host: HostApi): AdapterResult {
        var installed = 0
        installed += host.hookAllConstructors(QmLocators.eKeyDecryptor) { param ->
            EKeyStore.record(null, param.args.getOrNull(0) as? String)
        }
        if (host.hookBefore(QmLocators.eKeyDecryptFile) { param ->
                EKeyStore.record(param.args.getOrNull(0) as? String, param.args.getOrNull(2) as? String)
            }
        ) installed++

        if (host.hookAfter(QmLocators.eKeyTableQuery) { param ->
                EKeyStore.record(param.args.getOrNull(0) as? String, param.result as? String)
            }
        ) installed++
        if (host.hookBefore(QmLocators.eKeyTableInsert) { param ->
                EKeyStore.record(param.args.getOrNull(0) as? String, param.args.getOrNull(1) as? String)
            }
        ) installed++

        return AdapterResult.ok(installed)
    }
}