package md.alasdair.cute.onlinegame

import android.os.SystemClock
import kotlin.time.AbstractLongTimeSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeMark
import md.alasdair.cute.chess.Side

/**
 * Each Player's Clock as one reply gave it. Between replies the phone counts the running one
 * down itself, from when that reply arrived. The service alone decides that a Player ran out.
 */
data class Clocks(
    private val white: Duration,
    private val black: Duration,
    private val counting: Counting? = null
) {
    /** The Clock that runs, and when the reply that gave its time arrived. */
    data class Counting(val side: Side, val since: TimeMark)

    val running: Side? get() = counting?.side

    /** The running Clock reached zero on this phone's own count. */
    val ranOut: Boolean get() = running?.let { left(it) == Duration.ZERO } ?: false

    /** What [side] has left now, never below zero. */
    fun left(side: Side): Duration {
        val given = if (side == Side.White) white else black
        if (counting?.side != side) return given
        return (given - counting.since.elapsedNow()).coerceAtLeast(Duration.ZERO)
    }

    /** What [side]'s Clock reads: part seconds round up, so zero only when no time is left. */
    fun secondsLeft(side: Side): Int {
        val left = left(side)
        val whole = left.inWholeSeconds.toInt()
        return if (left > whole.seconds) whole + 1 else whole
    }

    companion object {
        /** Both Players' whole time, before either Clock runs. */
        val Full = Clocks(10.minutes, 10.minutes)
    }
}

/** Time since the phone started, counted while it sleeps, as a running Clock must be. */
object PhoneTime : AbstractLongTimeSource(DurationUnit.MILLISECONDS) {
    override fun read(): Long = SystemClock.elapsedRealtime()
}
