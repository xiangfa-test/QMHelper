package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.sPrefs

internal fun buildVariantHooks(): List<BaseHook> =
    if (sPrefs.getBoolean("enable_debug_hooks", false)) listOf(SSLHook, DebugHook) else emptyList()
