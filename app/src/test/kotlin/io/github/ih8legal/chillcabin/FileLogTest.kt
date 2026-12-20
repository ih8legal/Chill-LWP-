// TEMPORARY, goes with FileLog.kt.
package io.github.ih8legal.chillcabin

import org.junit.Assert.*
import org.junit.Test

class FileLogTest {
    @Test fun lineHasAllFields() {
        val l = FileLog.formatLine(0L, 12, 34, "abc123", "I", "hello", null)
        assertTrue(l, Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} pid=12 tid=34 gen=abc123 I hello""").matches(l))
    }
    @Test fun traceIsAppendedOnNewLines() {
        val l = FileLog.formatLine(0L, 1, 2, "g", "W", "boom", "java.lang.Error: x\n\tat a.b\n")
        assertTrue(l.endsWith(" W boom\njava.lang.Error: x\n\tat a.b"))
    }
    @Test fun rotatesOnlyWhenOverCapAndNonEmpty() {
        assertFalse(FileLog.shouldRotate(0, 1000, 100))
        assertFalse(FileLog.shouldRotate(50, 50, 100))
        assertTrue(FileLog.shouldRotate(50, 51, 100))
    }
}
