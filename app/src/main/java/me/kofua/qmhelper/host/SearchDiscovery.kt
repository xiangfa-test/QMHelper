package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod.DESKTOP_YUANBAO
import me.kofua.qmhelper.data.FeatureMethod.SEARCH_HINT
import me.kofua.qmhelper.data.FeatureMethod.SEARCH_YUANBAO
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.data.SearchPage
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.ModuleDiagnostics
import org.luckypray.dexkit.result.MethodData

/** Discovers search-page host classes separately from the other feature domains. */
internal class SearchDiscovery(private val dex: DexHelper) {

    fun resolve(info: HookInfo, init: MethodData?, desktop: MethodData?) {
        info.searchPage = SearchPage().apply {
            val fragmentData = init?.declaredClass ?: dex.classData(QQ + "fragment.search.OnlineSearchFragment")
            fragmentData?.let { fragment = clazz { name = it.name } }
            fragmentData?.methods?.unique { name == "initData" &&
                paramTypeNames == listOf("android.os.Bundle") }?.let { initialData = it.toInfo() }
            fragmentData?.methods?.unique { name == "initView" &&
                paramTypeNames == listOf(VIEW) }?.let { initView = it.toInfo() }
            fragmentData?.methods?.unique { name == "fitSkin" &&
                paramTypeNames.isEmpty() }?.let { fitSkin = it.toInfo() }

            val inputCandidates = dex.classesInPackage(QQ + "ui").filter { data ->
                data.methods.any { it.name == "setHint" &&
                    it.paramTypeNames == listOf(STRING, STRING, "boolean") }
            }
            (inputCandidates.firstOrNull { it.simpleName.contains("SearchInputAnimationView", ignoreCase = true) }
                ?: inputCandidates.singleOrNull()
                ?: inputCandidates.firstOrNull())?.let { candidate ->
                inputView = clazz { name = candidate.name }
                candidate.methods.unique { name == "setHint" &&
                    paramTypeNames == listOf(STRING, STRING, "boolean") }
                    ?.let { animatedHint = it.toInfo() }
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=searchInputView candidates=${inputCandidates.size} selected=${candidate.name}",
                )
            }

            val shortcutCandidates = dex.classesInPackage(QQ + "fragment.search.view").filter { data ->
                data.methods.any { it.name == "setData" && it.paramTypeNames == listOf(LIST) }
            }
            (shortcutCandidates.firstOrNull { it.simpleName.contains("SearchFunctionView", ignoreCase = true) }
                ?: shortcutCandidates.singleOrNull()
                ?: shortcutCandidates.firstOrNull())?.let { candidate ->
                shortcutsView = clazz { name = candidate.name }
                candidate.methods.unique { name == "setData" && paramTypeNames == listOf(LIST) }
                    ?.let { shortcuts = it.toInfo() }
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=searchShortcutsView candidates=${shortcutCandidates.size} selected=${candidate.name}",
                )
            }
        }

        val entrance = init?.usingFields.orEmpty().map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == init?.declaredClassName && it.typeName == VIEW
        }
        if (init != null && entrance != null) {
            info.featureMethods[SEARCH_YUANBAO] = init.toLocated()
            info.searchYuanbaoView = entrance.name
        }
        val searchClass = init?.declaredClass ?: dex.classData(QQ + "fragment.search.OnlineSearchFragment")
        searchClass?.methods?.unique {
            returnTypeName == "android.text.SpannableString" &&
                paramTypeNames == listOf(QQ + "business.online.response.gson.SearchResultHintItemGson")
        }?.let { info.featureMethods[SEARCH_HINT] = it.toLocated() }
        desktop?.let { info.featureMethods[DESKTOP_YUANBAO] = it.toLocated() }
    }

    private fun MethodData.toInfo() = method {
        name = this@toInfo.name
        paramTypes = this@toInfo.paramTypeNames.toTypedArray()
    }

    private fun MethodData.toLocated() = LocatedHostMethod(declaredClassName, name, paramTypeNames)

    private fun Iterable<MethodData>.unique(predicate: MethodData.() -> Boolean): MethodData? =
        filter(predicate).distinctBy { it.descriptor }.singleOrNull()
}
