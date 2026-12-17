package me.kofua.qmhelper.setting

import org.junit.Assert.*
import org.junit.Test

class ReleaseVersionTest {
    @Test fun hotfixIsBetweenBaseAndNextPatch() {
        assertTrue(requiresHotfix("1.5.2", "1.5.2-hotfix"))
        assertTrue(requiresHotfix("1.5.2-hotfix", "1.5.10-hotfix"))
        assertTrue(parseReleaseVersion("1.5.3")!! > parseReleaseVersion("1.5.2-hotfix")!!)
    }

    @Test fun installedOrNormalReleasesNeverBlock() {
        assertFalse(requiresHotfix("1.5.2-hotfix", "1.5.2-hotfix"))
        assertFalse(requiresHotfix("1.5.3", "1.5.2-hotfix"))
        assertFalse(requiresHotfix("1.5.2", "1.5.3"))
    }

    @Test fun malformedTagsAndTestBuildsDoNotBlock() {
        for (tag in listOf("1.5.3-beta", "1.5.3-hotfixhotfix", "1.5", "1.5.3-hotfix/evil")) {
            assertNull(parseReleaseVersion(tag))
        }
        assertFalse(requiresHotfix("1.5.2-test", "1.5.2-hotfix"))
    }
}
