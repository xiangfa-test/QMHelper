package me.kofua.qmhelper.setting

internal data class ReleaseVersion(
    val major: Int, val minor: Int, val patch: Int, val hotfix: Boolean,
) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion) =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch }, { it.hotfix })
}

internal fun parseReleaseVersion(version: String): ReleaseVersion? {
    val match = Regex("""([0-9]+)[.]([0-9]+)[.]([0-9]+)(-hotfix)?""").matchEntire(version) ?: return null
    val (major, minor, patch, suffix) = match.destructured
    return ReleaseVersion(
        major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null,
        patch.toIntOrNull() ?: return null, suffix.isNotEmpty(),
    )
}

internal fun requiresHotfix(current: String, candidate: String): Boolean {
    val target = parseReleaseVersion(candidate) ?: return false
    return target.hotfix && target > (parseReleaseVersion(current) ?: return false)
}
