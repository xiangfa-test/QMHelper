package me.kofua.qmhelper.host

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
            // 21.0.5.3 的设置框架（非混淆包名，全部可直读）：
            //   settings.base.Setting            条目模型（type/titleText/subRightDesc/…）
            //   settings.base.Setting$Builder    构造器（type/title/subRightDesc/click/build）
            //   settings.base.SettingPackage     包接口（createSettingProvider）
            //   settings.base.BaseSettingPackage 包实现（settings:List / settingProviders:List / notifyEvent）
            //   settings.packages.b              抽屉(更多设置)包，刷新方法里有 refreshSettingList: FORCE REFRESH
            //
            // 旧版锚点（DebugSettingFragment / PersonalCenterEntryView / BaseSettingFragment）全部消失，
            // 所以这里不再依赖它们：只解 Setting / Builder / 抽屉包刷新方法，够入口注入 + 面板渲染用。
            val settingBuilderClass = dexBuilderClass
                ?: "com.tencent.qqmusic.fragment.morefeatures.settings.base.Setting\$Builder".from(classLoader)
                ?: return@apply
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
                clazz = clazz {
                    name = "com.tencent.qqmusic.fragment.morefeatures.settings.view.SettingView\$d"
                        .from(classLoader)?.name
                        ?: "com.tencent.qqmusic.fragment.morefeatures.settings.view.SettingView\$d"
                }
                isSwitchOn = method { name = "isSwitchOn" }
                onSwitchStatusChange = method { name = "onSwitchStatusChange" }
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
            // 原生设置页（模块自己的页面，长得和 Q音 设置一模一样）：
            // 21.x 的框架还在 —— BaseRecyclerSettingFragment（title/settingPackage 抽象方法）
            // + BaseSettingPackage（createSettingProvider）。类名/方法名都没混淆，直接按名取。
            val baseRecyclerFragmentClass =
                "com.tencent.qqmusic.fragment.debug.BaseRecyclerSettingFragment".from(classLoader)
            val baseSettingPackageClass =
                "com.tencent.qqmusic.fragment.morefeatures.settings.base.BaseSettingPackage".from(classLoader)
            if (baseRecyclerFragmentClass != null && baseSettingPackageClass != null) {
                nativeUi = NativeSettingUi().apply {
                    fragmentClass = baseRecyclerFragmentClass.name
                    packageClass = baseSettingPackageClass.name
                    // 抽象方法名未混淆，核对过 descriptor：
                    //   title():String / settingPackage():BaseSettingPackage / createSettingProvider():CopyOnWriteArrayList
                    titleMethod = "title"
                    settingPackageMethod = "settingPackage"
                    createSettingProviderMethod = baseSettingPackageClass.methods
                        .firstOrNull { m -> CopyOnWriteArrayList::class.java.isAssignableFrom(m.returnType) }
                        ?.name ?: "createSettingProvider"
                }
                Log.d("原生设置页：BaseRecyclerSettingFragment / BaseSettingPackage 就绪")
            } else {
                Log.d("原生设置页：宿主框架类缺失，入口将退回自绘 Dialog")
            }
        }
        if (entryOnly) return setting.clazz.name.from(classLoader)
        personalEntryView = PersonalEntryView().apply {
            val entryViewClass =
                "com.tencent.qqmusic.fragment.morefeatures.settings.view.PersonalCenterEntryView"
                    .from(classLoader) ?: dexHelper.findMethodUsingString(
                    "PersonalCenterEntryView",
                ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                    ?.declaringClass ?: return@apply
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
            val settingFragmentClass =
                "com.tencent.qqmusic.fragment.morefeatures.SettingFeaturesFragment"
                    .from(classLoader) ?: dexHelper.findMethodUsingString(
                    "KEY_SETTING_JUMP_ITEM_ENUM",
                    parameterCount = 1,
                ).asSequence().firstNotNullOfOrNull {
                    dexHelper.decodeMethodIndex(it)
                }?.declaringClass ?: return@apply
            val settingListField = settingFragmentClass
                .findFieldByExactType(List::class.java) ?: return@apply
            clazz = clazz { name = settingFragmentClass.name }
            resume = baseFragment.resume
            settingList = field { name = settingListField.name }
        }
        dexBuilderClass?.declaringClass
    }
}
