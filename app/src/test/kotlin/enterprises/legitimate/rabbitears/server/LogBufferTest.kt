package enterprises.legitimate.rabbitears.server

import org.junit.Assert.assertEquals
import org.junit.Test

class LogBufferTest {
    @Test
    fun keepsTheNewestLinesInOrder() {
        val log = LogBuffer(capacity = 3)
        for (i in 1..5) log.add("line $i")

        assertEquals(listOf("line 3", "line 4", "line 5"), log.lines.value)
    }
}
