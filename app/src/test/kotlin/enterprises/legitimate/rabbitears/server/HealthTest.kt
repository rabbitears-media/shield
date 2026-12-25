package enterprises.legitimate.rabbitears.server

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthTest {
    @Test
    fun readsVersionNameAndId() {
        val h =
            parseHealth(
                """{"status":"ok","version":"0.60.0","setupRequired":false,"passwordReset":false,""" +
                    """"serverName":"Den","serverId":"0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"}""",
            )

        assertEquals(Health("0.60.0", "Den", "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"), h)
    }

    @Test
    fun aServerBeforeFirstRunHasNoNameOrId() {
        val h =
            parseHealth(
                """{"status":"ok","version":"0.60.0","setupRequired":true,"passwordReset":false}""",
            )

        assertEquals(Health("0.60.0", null, null), h)
    }

    @Test
    fun aNullNameOrIdIsAbsent() {
        val h = parseHealth("""{"version":"0.60.0","serverName":null,"serverId":null}""")

        assertEquals(Health("0.60.0", null, null), h)
    }

    @Test
    fun instanceNamesMatchTheServersOwn() {
        assertEquals("Rabbit Ears", instanceName(null))
        assertEquals("Rabbit Ears", instanceName(" \n "))
        assertEquals("Den TV", instanceName(" Den\nTV "))
        assertEquals("a".repeat(63), instanceName("a".repeat(70)))
        // 31 two-byte characters fill 62 bytes; a 4-byte emoji would pass 63 and is dropped whole.
        assertEquals("é".repeat(31), instanceName("é".repeat(31) + "😀"))
    }
}
