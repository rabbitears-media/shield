package enterprises.legitimate.rabbitears.server

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestartPolicyTest {
    @Test
    fun waitsLongerAfterEachQuickExitThenStaysStopped() {
        val policy =
            RestartPolicy(
                settled = 60.seconds,
                maxQuick = 5,
                first = 2.seconds,
                longest = 60.seconds,
            )

        assertEquals(2.seconds, policy.afterExit(1.seconds))
        assertEquals(4.seconds, policy.afterExit(1.seconds))
        assertEquals(8.seconds, policy.afterExit(1.seconds))
        assertEquals(16.seconds, policy.afterExit(59.seconds))
        assertNull(policy.afterExit(1.seconds))
    }

    @Test
    fun aSettledRunStartsTheCountAgain() {
        val policy =
            RestartPolicy(
                settled = 60.seconds,
                maxQuick = 3,
                first = 2.seconds,
                longest = 60.seconds,
            )
        policy.afterExit(1.seconds)
        policy.afterExit(1.seconds)

        assertEquals(2.seconds, policy.afterExit(10.minutes))
        assertEquals(2.seconds, policy.afterExit(1.seconds))
    }

    @Test
    fun neverWaitsLongerThanLongest() {
        val policy =
            RestartPolicy(
                settled = 60.seconds,
                maxQuick = 10,
                first = 20.seconds,
                longest = 30.seconds,
            )
        policy.afterExit(1.seconds)

        assertEquals(30.seconds, policy.afterExit(1.seconds))
        assertEquals(30.seconds, policy.afterExit(1.seconds))
    }
}
