package me.kofua.qmhelper.hook

import java.lang.ref.WeakReference

/** Reuses a filter plan without reusing the host's account- or page-specific rows. */
internal class MoreDrawerCache(
    private val entryTitle: String,
    private val titleOf: (Any?) -> String?,
    private val createEntry: () -> Any?,
) {
    data class Update(val changed: Boolean, val cacheHit: Boolean, val addedEntry: Boolean = false)

    private data class Plan(
        val visible: List<Int>,
        val needsEntry: Boolean,
    )

    private data class Applied(
        val target: WeakReference<MutableList<Any?>>,
        val original: List<WeakReference<Any>?>,
        val projected: List<WeakReference<Any>?>,
        val injectedEntry: WeakReference<Any>?,
        val titles: List<String?>,
        val hidden: Set<String>,
        val complete: Boolean,
    ) {
        fun matchesRows(rows: MutableList<Any?>) =
            target.get() === rows && projected.size == rows.size &&
                rows.indices.all { projected[it]?.get() === rows[it] }

        fun originalRows(): List<Any?>? = original.map { ref ->
            if (ref == null) null else ref.get() ?: return null
        }
    }

    private val plans = LinkedHashMap<List<String?>, Plan>(MAX_CACHED_PLANS, 0.75f, true)
    private var planOptions: Set<String> = emptySet()
    private var applied: Applied? = null

    @Synchronized
    fun apply(rows: MutableList<Any?>, hidden: Set<String>): Update {
        val active = applied?.takeIf { it.target.get() === rows }
        val previous = active?.takeIf { it.matchesRows(rows) }
        if (previous?.complete == true && previous.hidden == hidden &&
            rows.indices.all { titleOf(rows[it]) == previous.titles[it] }
        ) {
            return UNCHANGED
        }

        val currentTitles = rows.map(titleOf)
        // Projection and weak snapshots must be complete before changing the host list.
        val original = previous?.originalRows() ?: rows
        val titles = if (original === rows) currentTitles else original.map(titleOf)
        if (planOptions != hidden) {
            plans.clear()
            planOptions = hidden.toSet()
        }
        val cached = plans[titles]
        val currentPlan = cached ?: Plan(titles.indices.filter { index ->
            val title = titles[index]
            when (title) {
                entryTitle -> true
                "未成年模式", "未成年人模式" -> "青少年模式" !in hidden
                "铃声专区" -> "百变彩铃" !in hidden
                "注销账号" -> "注销帐号" !in hidden
                else -> title !in hidden
            }
        }.withoutEmptyGroups(titles), entryTitle !in titles).also { plan ->
            plans[titles] = plan
            // The host can alternate between an initial list and a refreshed list on every open.
            if (plans.size > MAX_CACHED_PLANS) plans.remove(plans.keys.first())
        }

        val projected = currentPlan.visible.mapTo(ArrayList()) { original[it] }
        val projectedTitles = currentPlan.visible.mapTo(ArrayList()) { titles[it] }
        val previousEntry = currentTitles.indexOf(entryTitle).takeIf { it >= 0 }?.let(rows::get)
        val entry = if (currentPlan.needsEntry) {
            previousEntry ?: active?.injectedEntry?.get()?.takeIf { titleOf(it) == entryTitle } ?: createEntry()
        } else {
            null
        }
        if (entry != null) {
            val index = minOf(1, projected.size)
            projected.add(index, entry)
            projectedTitles.add(index, entryTitle)
        }
        val originalRefs = original.map { it?.let(::WeakReference) }
        val changed = rows.size != projected.size || rows.indices.any { rows[it] !== projected[it] }
        if (changed) {
            rows.clear()
            rows.addAll(projected)
        }
        applied = Applied(
            WeakReference(rows), originalRefs,
            projected.map { it?.let(::WeakReference) }, entry?.let(::WeakReference), projectedTitles,
            planOptions, !currentPlan.needsEntry || entry != null,
        )
        return Update(changed, cacheHit = cached != null, addedEntry = entry != null && previousEntry == null)
    }

    // Only remove complete empty groups. A null title may belong to an interactive row.
    private fun List<Int>.withoutEmptyGroups(titles: List<String?>): List<Int> {
        val kept = ArrayList<Int>(size)
        var cursor = 0
        while (cursor < size) {
            if (titles[this[cursor]] == "blank space header" &&
                cursor + 1 < size && titles[this[cursor + 1]] == "blank space footer") {
                cursor += 2
                if (cursor < size && titles[this[cursor]] == "blank space") cursor++
            } else {
                kept.add(this[cursor++])
            }
        }
        return kept
    }

    private companion object {
        val UNCHANGED = Update(changed = false, cacheHit = true)
        const val MAX_CACHED_PLANS = 8
    }
}
