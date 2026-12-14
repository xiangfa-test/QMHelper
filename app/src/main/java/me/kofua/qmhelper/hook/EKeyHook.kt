package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.EKeyStore

/**
 * 采集宿主的 eKey，交给 [EKeyStore] 保管。
 *
 * 三个采集点（锚点见 [QmLocators]）：
 *  - `EKeyDecryptor.<init>(String eKey)` —— 当前曲目的 key；
 *  - `EKeyDecryptor$a#a(src, dest, eKey)` —— 文件路径与 key 的对应关系；
 *  - `AudioStreamFileEKeyTable#query/insertOrUpdate` —— 宿主锁定表。
 *
 * 只挂方法/构造器，不读宿主静态字段（读取会触发 `<clinit>` 并加载 native 库）。
 */
object EKeyHook : BaseHook("EKeyHook") {

    override fun install(host: HostApi) {
        host.hookAllConstructors(QmLocators.eKeyDecryptor) { param ->
            EKeyStore.record(null, param.args.getOrNull(0) as? String)
        }
        host.hookBefore(QmLocators.eKeyDecryptFile) { param ->
            EKeyStore.record(param.args.getOrNull(0) as? String, param.args.getOrNull(2) as? String)
        }

        host.hookAfter(QmLocators.eKeyTableQuery) { param ->
            EKeyStore.record(param.args.getOrNull(0) as? String, param.result as? String)
        }
        host.hookBefore(QmLocators.eKeyTableInsert) { param ->
            EKeyStore.record(param.args.getOrNull(0) as? String, param.args.getOrNull(1) as? String)
        }

    }
}