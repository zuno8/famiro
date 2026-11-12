package famiro.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionTest {
    @Test
    fun higherPartsAreNewer() {
        assertTrue(Version.newer("v0.2.0", "0.1.9"))
        assertTrue(Version.newer("1.0", "0.9.9"))
        assertTrue(Version.newer("0.1.10", "0.1.9"))
    }

    @Test
    fun sameOrOlderIsNotNewer() {
        assertFalse(Version.newer("0.1.0", "0.1.0"))
        assertFalse(Version.newer("0.1", "0.1.0"))
        assertFalse(Version.newer("0.0.9", "0.1.0"))
    }

    @Test
    fun malformedIsNeverNewer() {
        assertFalse(Version.newer("latest", "0.1.0"))
        assertFalse(Version.newer("1.0.0-beta", "0.1.0"))
    }
}
