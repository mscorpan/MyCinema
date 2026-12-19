package md.scorpan.mycinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseCodeTest {
    @Test fun readsWorkflowTag() {
        assertEquals(123, releaseCode("v1.0.123"))
    }

    @Test fun acceptsUppercasePrefix() {
        assertEquals(42, releaseCode("V1.0.42"))
    }

    @Test fun rejectsIncompleteOrUnrelatedTags() {
        listOf("", "v1.0.", "dev.99", "12", "v1.0.2-beta", "v1.0.1.2").forEach {
            assertNull(it, releaseCode(it))
        }
    }

    @Test fun rejectsInvalidBuildNumbers() {
        listOf("0", "-1", "+1", "2147483648", " 1").forEach {
            assertNull(it, releaseCode("v1.0." + it))
        }
    }
}
