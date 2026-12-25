package enterprises.legitimate.rabbitears.server

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Whether, and after how long, to start the server again once it exits on its own. A run shorter
 * than [settled] is a quick exit; the wait after each quick exit in a row doubles from [first] up
 * to [longest], and at the [maxQuick]th the server is left stopped. A settled run clears the count.
 */
class RestartPolicy(
    private val settled: Duration = 60.seconds,
    private val maxQuick: Int = 5,
    private val first: Duration = 2.seconds,
    private val longest: Duration = 60.seconds,
) {
    private var quick = 0

    /** The wait before the next start after a run of [ran], or null to stay stopped. */
    fun afterExit(ran: Duration): Duration? {
        quick = if (ran < settled) quick + 1 else 0
        if (quick >= maxQuick) return null
        var wait = first
        repeat(quick - 1) { wait = minOf(wait * 2, longest) }
        return wait
    }
}
