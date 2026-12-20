package li.gkd.app.apkhandoff

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import li.gkd.app.apkhandoff.ApkHandoffPolicy.Listing
import li.gkd.app.apkhandoff.ApkHandoffPolicy.Row

class ApkHandoffPolicyTest {
    private val name = "AutoAndroid-1.13.2-93c4f8c-signed.apk"
    private val since = LocalDateTime.parse("2026-12-21T06:52:26")
    private val now = LocalDateTime.parse("2026-12-21T06:53:00")
    private val exact = Row(name, "Dec 21 \u200e06:52")
    private val older = Row("Other.apk", "Dec 21 \u200e06:51")
    private fun list(vararg rows: Row, atTop: Boolean = true, more: Boolean = false) =
        Listing(rows.toList(), atTop, more)

    @Test
    fun exactFreshRowMustBeUniqueAndNotNecessarilyFirst() {
        assertTrue(ApkHandoffPolicy.mayDownload(name, list(older, more = true), since, now))
        assertEquals(1, ApkHandoffPolicy.findNewRow(
            name, list(Row("Another.apk", "Dec 21 06:53"), exact, older, more = true), since, now,
        ))
        assertFalse(ApkHandoffPolicy.mayDownload(name, list(exact, older), since, now))
        for (bad in listOf(
            list(exact, exact, older), list(exact.copy(displayedTime = "Dec 21 06:51")),
            list(exact.copy(fileName = name.replace(".apk", " (1).apk"))),
            list(exact.copy(displayedTime = "Unknown")),
            list(older, exact), list(exact, atTop = false), list(exact, more = true),
        )) assertNull(ApkHandoffPolicy.findNewRow(name, bad, since, now))
    }

    @Test
    fun pathsAndUnexpectedFileSuffixesNeverQualify() {
        for (bad in listOf("foo/bar.apk", "../foo.apk", "foo.apk.zip", "foo.APK", "foo..apk", "foo (1).apk")) {
            assertFalse(ApkHandoffPolicy.isApkName(bad))
        }
    }
}
