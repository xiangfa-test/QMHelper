package me.kofua.qmhelper.host

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.paramTypes
import me.kofua.qmhelper.utils.*
import java.lang.Class as JavaClass
import java.util.concurrent.CopyOnWriteArrayList

/** Locates the QQ Music settings adapter behind the module's presentation layer. */
internal class NativeSettingsDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo, entryOnly: Boolean = false): JavaClass<*>? = with(info) {
        val dexBuilderClass = dexHelper.findMethodUsingString(
            "onSwitchLister can't be null while type is TYPE_SWITCH"
        ).firstOrNull()?.declaringClass
        setting = Setting().apply {
            // 21.0.5.3 设置框架（未混淆）：Setting 条目模型 / Setting$Builder / 抽屉包刷新 refreshSettingList: FORCE REFRESH；旧锚点已消失。
            val settingBuilderClass = dexBuilderClass ?: return@apply
            val settingClass = settingBuilderClass.declaringClass ?: return@apply
            val withMethod = settingClass.declaredMethods.find {
                it.isStatic && it.returnType == settingBuilderClass
            } ?: return@apply
            val fields = settingClass.declaredFields
            fun namedField(vararg names: String): me.kofua.qmhelper.data.Field =
                names.firstNotNullOfOrNull { n -> fields.find { it.name == n } }
                    ?.let { f -> field { name = f.name } } ?: defField

            clazz = clazz { name = settingClass.name }
            with = method { name = withMethod.name }
            type = namedField("type")
            title = namedField("titleText", "title")
            // 21.x 右侧灰字叫 subRightDesc（旧版是 rightDesc）
            rightDesc = namedField("subRightDesc", "rightDesc")
            redDotListener = namedField("redDotListener")

            builder = SettingBuilder().apply {
                clazz = clazz { name = settingBuilderClass.name }
                build = method { name = settingBuilderClass.declaredMethods
                    .firstOrNull { it.returnType == settingClass }?.name ?: "build" }
            }
            // 宿主的开关回调接口（SettingView$d）：只有两个方法，名字未混淆
            switchListener = SwitchListener().apply {
                val listener = settingClass.declaredClasses.firstOrNull { candidate ->
                    candidate.declaredMethods.any { it.name == "isSwitchOn" && it.parameterCount == 0 } &&
                        candidate.declaredMethods.any { it.name == "onSwitchStatusChange" && it.parameterCount == 1 }
                } ?: return@apply
                clazz = clazz { name = listener.name }
                isSwitchOn = method { name = listener.declaredMethods.first { it.name == "isSwitchOn" }.name }
                onSwitchStatusChange = method {
                    name = listener.declaredMethods.first { it.name == "onSwitchStatusChange" }.name
                    paramTypes = listener.declaredMethods.first { it.name == "onSwitchStatusChange" }.paramTypes
                }
            }

            // 抽屉设置包（我的 → 更多设置）：入口注入点在它的刷新方法上。
            dexHelper.findMethodUsingString("refreshSettingList: FORCE REFRESH").firstOrNull()
                ?.let { refreshMethod ->
                    drawerSettingPack = DrawerSettingPack().apply {
                        clazz = clazz { name = refreshMethod.declaringClass.name }
                        refresh = method {
                            name = refreshMethod.name
                            paramTypes = refreshMethod.parameterTypes.map { it.name }.toTypedArray()
                        }
                        createSettingProvider = method {
                            name = refreshMethod.declaringClass.methods
                                .firstOrNull { m -> m.returnType == CopyOnWriteArrayList::class.java }?.name
                                ?: "createSettingProvider"
                        }
                    }
                }
            if (entryOnly) return@apply
            // 原生设置页：21.x 的 BaseRecyclerSettingFragment + BaseSettingPackage 未混淆，直接按名取。
            val baseRecyclerFragmentClass = hostClasses["baseRecyclerSettingFragment"]?.from(classLoader)
            val baseSettingPackageClass = hostClasses["baseSettingPackage"]?.from(classLoader)
            if (baseRecyclerFragmentClass != null && baseSettingPackageClass != null) {
                nativeUi = NativeSettingUi().apply {
                    fragmentClass = baseRecyclerFragmentClass.name
                    packageClass = baseSettingPackageClass.name
                    // 抽象方法名未混淆：title / settingPackage / createSettingProvider。
                    titleMethod = "title"
                    settingPackageMethod = "settingPackage"
                    createSettingProviderMethod = baseSettingPackageClass.methods
                        .firstOrNull { m -> CopyOnWriteArrayList::class.java.isAssignableFrom(m.returnType) }
                        ?.name ?: "createSettingProvider"
                    val nativeTypes = discoverNativeTypes(baseSettingPackageClass)
                    eventClass = nativeTypes?.first?.name.orEmpty()
                    providerClass = nativeTypes?.second?.name.orEmpty()
                    ModuleDiagnostics.event(
                        "dexkitDiscovery",
                        "role=nativeSettingsTypes source=structure " +
                            "event=${eventClass.ifEmpty { "MISS" }} provider=${providerClass.ifEmpty { "MISS" }}",
                    )
                    if (eventClass.isEmpty() || providerClass.isEmpty()) {
                        Log.w("原生设置页：Event/Provider 结构定位不完整，将使用稳定回退")
                    } else {
                        Log.d("原生设置页：Event=$eventClass Provider=$providerClass")
                    }
                }
                Log.d("原生设置页：BaseRecyclerSettingFragment / BaseSettingPackage 就绪")
            } else {
                Log.d("原生设置页：宿主框架类缺失，入口将退回自绘 Dialog")
            }
        }
        if (entryOnly) return setting.clazz.name.from(classLoader)
        personalEntryView = PersonalEntryView().apply {
            val entryViewClass = dexHelper.findMethodUsingString("PersonalCenterEntryView").firstOrNull()
                ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass ?: return@apply
            val updateMethod = entryViewClass.declaredMethods.find {
                it.isSynthetic && it.parameterTypes.size == 1
            } ?: return@apply
            val rightDescViewField = entryViewClass.declaredFields.find {
                TextView::class.java.isAssignableFrom(it.type)
            } ?: return@apply
            val redDotViewField = entryViewClass.declaredFields.find {
                ImageView::class.java.isAssignableFrom(it.type)
            } ?: return@apply
            clazz = clazz { name = entryViewClass.name }
            update = method {
                name = updateMethod.name
                paramTypes = updateMethod.paramTypes
            }
            rightDescView = field { name = rightDescViewField.name }
            redDotView = field { name = redDotViewField.name }
        }
        bannerTips = me.kofua.qmhelper.data.BannerTips().apply {
            val showStyledToastMethod = dexHelper.findMethodUsingString(
                "showToast() >>> IS USING QPLAY_AUTO, FORBID BANNER_TIPS",
                parameterCount = 7,
            ).asSequence().firstNotNullOfOrNull {
                dexHelper.decodeMethodIndex(it)
            } ?: return@apply
            clazz = clazz { name = showStyledToastMethod.declaringClass.name }
            showStyledToast = method { name = showStyledToastMethod.name }
        }
        settingFragment = SettingFragment().apply {
            val settingFragmentClass = dexHelper.findMethodUsingString(
                    "KEY_SETTING_JUMP_ITEM_ENUM",
                    parameterCount = 1,
                ).asSequence().firstNotNullOfOrNull {
                    dexHelper.decodeMethodIndex(it)
                }?.declaringClass ?: return@apply
            val settingListField = settingFragmentClass
                .findFieldByExactType(List::class.java) ?: return@apply
            clazz = clazz { name = settingFragmentClass.name }
            // 7855 still declares resume()V on the settings page; its old base-class log anchor is optional.
            resume = settingFragmentClass.declaredMethods.firstOrNull {
                it.name == "resume" && it.parameterCount == 0 && it.returnType == Void.TYPE &&
                    !it.isStatic && !it.isAbstract
            }?.let { target -> method { name = target.name; paramTypes = target.paramTypes } } ?: baseFragment.resume
            settingList = field { name = settingListField.name }
        }
        dexBuilderClass?.declaringClass
    }

    /**
     * The provider is a concrete class with (Context, Event) and a create/getSetting method.
     * Deriving the event type from that constructor avoids depending on SettingEvent's name.
     */
    private fun discoverNativeTypes(basePackage: JavaClass<*>): Pair<JavaClass<*>, JavaClass<*>>? {
        val packageName = basePackage.`package`?.name?.takeIf { it.isNotEmpty() }
            ?: return null
        val candidates = dexHelper.classesInPackage(packageName).mapNotNull { data ->
            val type = runCatching { data.getInstance(classLoader) }.getOrNull() ?: return@mapNotNull null
            if (type.isInterface) return@mapNotNull null
            val constructor = type.declaredConstructors.firstOrNull { candidate ->
                val params = candidate.parameterTypes
                params.size == 2 && Context::class.java.isAssignableFrom(params[0]) && params[1].isInterface
            } ?: return@mapNotNull null
            val methods = type.declaredMethods
            val score = (if (type.simpleName.contains("Provider", ignoreCase = true)) 3 else 0) +
                (if (methods.any { it.name == "create" }) 2 else 0) +
                (if (methods.any { it.name == "getSetting" }) 2 else 0)
            if (score < 3) return@mapNotNull null
            Triple(type, constructor.parameterTypes[1], score)
        }
        val selected = candidates.maxWithOrNull(
            compareBy<Triple<JavaClass<*>, JavaClass<*>, Int>> { it.third }
                .thenBy { it.first.simpleName.contains("Provider", ignoreCase = true) },
        ) ?: return null
        if (candidates.size > 1) {
            Log.w("原生设置页 Provider 候选 ${candidates.size} 个，取 ${selected.first.name}")
            ModuleDiagnostics.event(
                "dexkitDiscovery",
                "role=nativeSettingsTypes candidates=${candidates.size} selected=${selected.first.name}",
            )
        }
        return selected.second to selected.first
    }
}
