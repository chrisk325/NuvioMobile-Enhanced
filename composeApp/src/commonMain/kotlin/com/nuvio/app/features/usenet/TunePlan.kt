package com.nuvio.app.features.usenet

/**
 * The decisions of a tuning run, kept apart from the network so they can be tested.
 *
 * The limit check finds how many connections the account really accepts: a connection allowance
 * above it gets refusals, and the engine keeps retrying them during playback. The port and
 * connection rounds then measure download speed with real articles.
 */
internal object TunePlan {
    /** At most this many connections are opened to find the limit, unless the allowance is higher. */
    const val PROBE_CAP = 100
    const val MAX_PROBE = 200
    /** Connections opened together before confirming a refusal with one more sign-in. */
    const val PROBE_BATCH = 8
    /** Connections used to compare ports: few enough to leave the line room, enough to fill most. */
    const val PORT_CONNECTIONS = 8
    /** Readings within this share of the best are as fast. */
    const val GOOD_ENOUGH = 0.95
    /** Another port must be this much faster than the current one to replace it. */
    const val PORT_WIN = 1.10
    /** A step adding less than this over the best so far counts as no gain; two in a row end the round. */
    const val GAIN = 1.03
    private val LADDER = listOf(4, 8, 12, 16, 24, 32, 48, 64, 80, 100, 128, 160, 200)

    fun probeCap(allowance: Int) = maxOf(PROBE_CAP, allowance).coerceAtMost(MAX_PROBE)

    /**
     * Connections that may be used: the limit less a tenth (at least one), so a second device or
     * a slot the server has not yet freed does not cause refusals. Without a limit, what was tried.
     */
    fun usable(limit: Int?, tried: Int): Int = if (limit == null) tried else maxOf(1, limit - maxOf(1, limit / 10))

    /** The counts the connection round measures, up to [usable]. */
    fun ladder(usable: Int): List<Int> = (LADDER.filter { it < usable } + usable).distinct()

    /** TLS ports stay TLS: a plain port would send the login unencrypted. The current port first. */
    fun ports(provider: UsenetProvider): List<Pair<Int, Boolean>> =
        (listOf(provider.port to provider.tls) + if (provider.tls) listOf(563 to true, 443 to true)
            else listOf(119 to false)).distinct()

    fun averages(readings: List<TuneReading>, key: (TuneReading) -> Int): Map<Int, Double> =
        readings.groupBy(key).mapValues { (_, same) -> same.map { it.mbps }.average() }

    /** The fewest connections within [GOOD_ENOUGH] of the best average; null without a reading. */
    fun fastestConnections(readings: List<TuneReading>): Int? {
        val speeds = averages(readings) { it.connections }
        val best = speeds.values.maxOrNull()?.takeIf { it > 0 } ?: return null
        return speeds.filterValues { it >= best * GOOD_ENOUGH }.keys.min()
    }

    /**
     * The allowance to recommend. With a known [limit] it is never above the usable share of it.
     * It is not lowered otherwise: unused connections cost nothing and help seeks and slow periods,
     * and without a refusal there is no evidence of a limit. It is raised when more connections
     * measured clearly faster.
     */
    fun recommend(current: Int, fastest: Int, limit: Int?, tried: Int,
        initial: Map<Int, Double>, repeats: Map<Int, Double>): Int {
        fun fasterThanCurrent(speeds: Map<Int, Double>): Boolean {
            val baseline = speeds[current] ?: return false
            val candidate = speeds[fastest] ?: return false
            return baseline < candidate * GOOD_ENOUGH
        }
        val wanted = if (fastest > current && fasterThanCurrent(initial) && fasterThanCurrent(repeats)) fastest else current
        return if (limit == null) wanted else wanted.coerceAtMost(usable(limit, tried))
    }

    /**
     * The counts to measure again before [recommend]: the saved and proposed ones, when a raise is
     * possible. Otherwise none. Without a measured saved count below the [candidate], [recommend]
     * keeps the saved allowance (within the limit) whatever a repeat measures, so repeating would
     * only cost data.
     */
    fun countsToRepeat(current: Int, candidate: Int, initial: Map<Int, Double>): List<Int> =
        if (candidate > current && current in initial) listOf(current, candidate) else emptyList()

    /** Compare working ports at the same number of signed-in connections. */
    fun pickPort(readings: List<TuneReading>, current: Pair<Int, Boolean>,
        remeasure: (TuneReading, Int) -> TuneReading?): Pair<Int, Boolean>? {
        val working = readings.filter { it.mbps > 0 }
        val count = working.minOfOrNull { it.connections } ?: return null
        val comparable = working.mapNotNull { reading ->
            if (reading.connections == count) reading
            else remeasure(reading, count)?.takeIf { it.connections == count }
        }
        fun isCurrent(reading: TuneReading) = reading.port == current.first && reading.tls == current.second
        val now = comparable.find(::isCurrent)
        // Keep a working current port if its equal-count recheck failed.
        if (now == null && working.any(::isCurrent)) return current
        val best = comparable.maxBy { it.mbps }
        return if (now != null && best.mbps < now.mbps * PORT_WIN) current else best.port to best.tls
    }

    /** True when the last two steps of a rising round each added less than [GAIN] over the best before them. */
    fun stopRising(speeds: List<Double>): Boolean {
        if (speeds.size < 3) return false
        fun noGain(i: Int) = speeds[i] < speeds.subList(0, i).max() * GAIN
        return noGain(speeds.lastIndex) && noGain(speeds.lastIndex - 1)
    }

    /** A finished step waits at least this long for the replies still due after QUIT, and at most [MAX_DRAIN_MS]. */
    const val MIN_DRAIN_MS = 3_000L
    const val MAX_DRAIN_MS = 15_000L

    /**
     * How long a finished step waits for the replies still in flight after QUIT: twice the time
     * [pipeline] bodies per connection take at the step's speed, within bounds. Some servers keep
     * counting a connection closed in the middle of a reply for minutes; past the bound it is
     * closed anyway.
     */
    fun drainMs(connections: Int, pipeline: Int, bodyBytes: Double, bytesPerSecond: Double): Long {
        if (bodyBytes <= 0 || bytesPerSecond <= 0) return MIN_DRAIN_MS
        val expectedMs = connections * pipeline * bodyBytes / bytesPerSecond * 1000
        return (2 * expectedMs).toLong().coerceIn(MIN_DRAIN_MS, MAX_DRAIN_MS)
    }

    /** Message ids of an NZB's segments, in order. */
    fun messageIds(nzb: String): List<String> =
        Regex("<segment\\b[^>]*>\\s*<?([^<>\\s]+?)>?\\s*</segment>").findAll(nzb).map { it.groupValues[1] }.toList()
}
