package app.transittracker.server.live

import app.transittracker.model.ServiceTime
import app.transittracker.model.WallClock
import app.transittracker.server.spi.ServerConfig
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.random.Random

/**
 * Token-bucket rate limiter (implemented as GCRA, so waiters reserve a slot and sleep exactly once).
 * Allows a burst of [burst] calls, then [permitsPerSecond] on average.
 *
 * @param nanoTime monotonic clock; injectable for tests running in virtual time.
 */
class RateLimiter(
    permitsPerSecond: Int,
    private val burst: Int = permitsPerSecond.coerceAtLeast(1),
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private val intervalNanos: Long = 1_000_000_000L / permitsPerSecond.coerceAtLeast(1)
    private val toleranceNanos: Long = (burst - 1).coerceAtLeast(0) * intervalNanos
    private val lock = Any()
    private var theoreticalArrival: Long = Long.MIN_VALUE

    /** Suspends until a call is allowed. */
    suspend fun acquire() {
        val waitNanos = reserve(Long.MAX_VALUE) ?: return
        if (waitNanos > 0) delay((waitNanos + 999_999) / 1_000_000)
    }

    /**
     * Reserves the next slot and returns how long to wait for it (nanoseconds, 0 or more), or
     * null, reserving nothing, when that wait would be longer than [maxWaitNanos]. The caller
     * then waits that long itself.
     */
    fun reserve(maxWaitNanos: Long): Long? = synchronized(lock) {
        val now = nanoTime()
        val tat = if (theoreticalArrival == Long.MIN_VALUE) now else maxOf(theoreticalArrival, now)
        val wait = (tat - toleranceNanos - now).coerceAtLeast(0)
        if (wait > maxWaitNanos) return@synchronized null
        theoreticalArrival = tat + intervalNanos
        wait
    }
}

/**
 * Counts TfNSW calls per Sydney calendar day and refuses calls once [budget] is reached.
 * The count is persisted to [file] so restarts do not reset it.
 */
class DailyCallBudget(
    private val budget: Int,
    private val file: Path,
    private val clock: WallClock,
) {
    private var day: String = ""
    private var count: Int = 0
    private var exhaustedLogged = false

    init {
        load()
    }

    /** Calls made so far today (Australia/Sydney). */
    val callsToday: Int
        @Synchronized get() {
            rollover()
            return count
        }

    /** True if the budget for today is used up. */
    val exhausted: Boolean
        @Synchronized get() {
            rollover()
            return count >= budget
        }

    /** True while fewer than [limit] (at most the budget) calls have been made today. */
    @Synchronized
    fun hasRoom(limit: Int = budget): Boolean {
        rollover()
        return count < minOf(limit, budget)
    }

    /**
     * Records one call and returns true, or returns false (recording nothing) if the budget is used
     * up, or [limit] calls (a lower bound for less important calls) have been made today.
     */
    @Synchronized
    fun tryConsume(limit: Int = budget): Boolean {
        rollover()
        if (count >= limit && limit < budget) return false
        if (count >= budget) {
            if (!exhaustedLogged) {
                log.warn("Daily TfNSW call budget of {} reached for {}; serving cached data until Sydney midnight", budget, day)
                exhaustedLogged = true
            }
            return false
        }
        count++
        save()
        return true
    }

    private fun rollover() {
        val today = ServiceTime.localDate(clock.nowMillis())
        if (today != day) {
            day = today
            count = 0
            exhaustedLogged = false
        }
    }

    private fun load() {
        try {
            if (Files.exists(file)) {
                val parts = Files.readString(file).trim().split(' ')
                if (parts.size == 2) {
                    day = parts[0]
                    count = parts[1].toInt()
                }
            }
        } catch (e: Exception) {
            log.warn("Could not read call counter {}: {}", file, e.toString())
        }
        rollover()
    }

    private fun save() {
        try {
            Files.createDirectories(file.toAbsolutePath().parent)
            val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
            Files.writeString(tmp, "$day $count\n")
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            log.warn("Could not persist call counter {}: {}", file, e.toString())
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DailyCallBudget::class.java)
    }
}

/**
 * Exponential backoff for one feed: 30 s, 60 s, 120 s ... capped at 300 s, plus up to 20 % jitter
 * (never beyond the cap).
 */
class BackoffPolicy(
    private val baseMs: Long = 30_000,
    private val maxMs: Long = 300_000,
    private val jitter: Double = 0.2,
    private val random: Random = Random.Default,
) {
    /** Backoff after the [consecutiveErrors]-th consecutive failure (1-based). */
    fun delayMs(consecutiveErrors: Int): Long {
        val exponent = (consecutiveErrors - 1).coerceIn(0, 20)
        val base = minOf(maxMs, baseMs shl exponent)
        val withJitter = base + (base * jitter * random.nextDouble()).toLong()
        return minOf(maxMs, withJitter)
    }

    companion object {
        /** Statuses TfNSW has been seen to use for over-limit responses. */
        val THROTTLE_STATUSES = setOf(401, 403, 429, 503)
    }
}

/** How much a TfNSW call matters when the day's budget runs low. */
enum class CallPriority {
    /** Journey planning, and feeds kept fresh for watches (push alerts): may use the whole budget. */
    ESSENTIAL,

    /** Live data for phones looking at a screen: stops short of the reserve ([TfnswQuota.screenLimit]). */
    SCREEN,
}

/** The answer of [TfnswQuota.take]. */
enum class Grant {
    /** Go ahead: the call is counted and its per-second slot has come. */
    GRANTED,

    /** Today's budget (or, for [CallPriority.SCREEN], the part of it outside the reserve) is used up. */
    BUDGET_USED,

    /** So many calls are queued that this one would wait longer than allowed; nothing was taken. */
    BUSY,
}

/**
 * The TfNSW quota of one API key, shared by every caller on the server (live feeds and the journey
 * planner): TfNSW counts calls per key across all endpoints, so there is exactly one [budget] and
 * one per-second [rateLimiter] per process. Built once in `:server:app`'s wiring and passed to each
 * module; `/status` reads the combined count from here.
 */
class TfnswQuota(
    val budget: DailyCallBudget,
    val rateLimiter: RateLimiter,
    /** Today's limit, for status output. */
    val dailyBudget: Int,
    /** Calls kept for [CallPriority.ESSENTIAL] callers (see [ServerConfig.reservedCalls]). */
    val reservedCalls: Int = 0,
    private val clock: WallClock? = null,
) {
    /**
     * Takes one call from today's budget and waits for its per-second slot. [CallPriority.SCREEN]
     * calls stop at [screenLimit]. A call that would queue for longer than [maxWaitMs] behind
     * others is refused as [Grant.BUSY] at once, taking nothing, so callers can serve what they
     * have (live data) or say "try again" (planning) instead of hanging.
     */
    suspend fun take(priority: CallPriority = CallPriority.ESSENTIAL, maxWaitMs: Long = MAX_QUEUE_WAIT_MS): Grant {
        val limit = if (priority == CallPriority.SCREEN) screenLimit() else dailyBudget
        if (!budget.hasRoom(limit)) {
            if (budget.exhausted) budget.tryConsume() // logs "budget reached" once
            return Grant.BUDGET_USED
        }
        val waitNanos = rateLimiter.reserve(maxWaitMs * 1_000_000) ?: return Grant.BUSY
        // Another caller may have taken the last call meanwhile; the reserved slot then goes unused.
        if (!budget.tryConsume(limit)) return Grant.BUDGET_USED
        if (waitNanos > 0) delay((waitNanos + 999_999) / 1_000_000)
        return Grant.GRANTED
    }

    /** [take] for one-off callers (tt-admin): true when granted. */
    suspend fun acquire(): Boolean = take() == Grant.GRANTED

    /**
     * How many calls today screen fetches may use: the budget less the part of [reservedCalls]
     * still needed for the rest of the Sydney day (all of it at midnight, none at the end).
     */
    fun screenLimit(): Int {
        if (reservedCalls <= 0 || clock == null) return dailyBudget
        val local = java.time.Instant.ofEpochMilli(clock.nowMillis()).atZone(SYDNEY)
        val dayFraction = local.toLocalTime().toSecondOfDay() / 86_400.0
        return dailyBudget - (reservedCalls * (1 - dayFraction)).toInt()
    }

    /** Calls made today (Australia/Sydney) by every caller. */
    val callsToday: Int get() = budget.callsToday

    /** True when today's budget is used up. */
    val exhausted: Boolean get() = budget.exhausted

    companion object {
        /** File in [ServerConfig.dataDir] holding today's TfNSW call count (all endpoints). */
        const val CALL_COUNTER_FILE: String = "live-calls-today.txt"

        /** Longest a call may queue for its per-second slot before it is refused as [Grant.BUSY]. */
        const val MAX_QUEUE_WAIT_MS: Long = 10_000

        private val SYDNEY: java.time.ZoneId = java.time.ZoneId.of("Australia/Sydney")

        /**
         * The per-second limiter for TfNSW: evenly spaced calls, no burst. TfNSW's gateway enforces
         * its 5/s like a spike arrest (one call per 200 ms), not per calendar second: on 11 Nov 2026
         * a burst of three calls within 60 ms got HTTP 429 although only six were made that second.
         */
        fun rateLimiter(perSecond: Int, nanoTime: () -> Long = System::nanoTime): RateLimiter =
            RateLimiter(perSecond, burst = 1, nanoTime = nanoTime)

        /** The quota from [config]: [ServerConfig.dailyCallBudget] and [ServerConfig.maxCallsPerSecond]. */
        fun fromConfig(
            config: ServerConfig,
            clock: WallClock,
            rateLimiter: RateLimiter = rateLimiter(config.maxCallsPerSecond),
        ): TfnswQuota = TfnswQuota(
            budget = DailyCallBudget(config.dailyCallBudget, config.dataDir.resolve(CALL_COUNTER_FILE), clock),
            rateLimiter = rateLimiter,
            dailyBudget = config.dailyCallBudget,
            reservedCalls = config.reservedCalls.coerceIn(0, config.dailyCallBudget),
            clock = clock,
        )
    }
}
