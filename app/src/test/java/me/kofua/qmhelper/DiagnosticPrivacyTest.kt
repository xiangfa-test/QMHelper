package me.kofua.qmhelper

import me.kofua.qmhelper.utils.DiagnosticPrivacy
import org.junit.Assert.*
import org.junit.Test

class DiagnosticPrivacyTest {
    @Test fun stripsUrlCredentialsQueryAndFragment() {
        assertEquals("https://example.org/path?***", DiagnosticPrivacy.url("https://u:password@example.org/path?TOKEN=secret&x=%3F#private"))
        assertEquals("***", DiagnosticPrivacy.url("not a URL?token=oops"))
    }
    @Test fun filtersNestedTypedFieldsAndEmbeddedUrlsBeforeTruncation() {
        val result = DiagnosticPrivacy.body("""{"list":[{"accessToken":"secret","uin":123456,"link":"https://x.test/a?sig=bad","misc":"embedded password"}],"count":3}""", 4000)
        for (value in listOf("secret", "123456", "sig=bad", "embedded password")) assertFalse(result.contains(value))
        assertTrue(result.contains("\"count\":3"))
    }
    @Test fun rawMalformedAndOversizedPayloadsAreNotCopied() {
        for (raw in listOf("token=private", "{\"key\":\"private", "private".repeat(10000))) {
            assertFalse(DiagnosticPrivacy.body(raw, 100).contains("private"))
        }
    }
}
