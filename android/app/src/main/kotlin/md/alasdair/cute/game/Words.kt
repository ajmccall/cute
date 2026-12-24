package md.alasdair.cute.game

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side

/** Text as shown, and as a screen reader speaks it. */
internal class Spoken(val shown: String, val spoken: String)

@Composable
internal fun points(count: Int) = pluralStringResource(R.plurals.points, count, count)

@Composable
internal fun sideName(side: Side) =
    stringResource(if (side == Side.White) R.string.side_white else R.string.side_black)

/**
 * A total of [halves] half points with its unit: 3 points, ½ point, 4½ points; spoken with
 * "half a point" or "and a half".
 */
@Composable
internal fun pointsTotal(halves: Int): Spoken = total(halves, HalfStrings.WithUnit) { points(it) }

/** A total of [halves] half points without a unit, as in the ledger: 16, ½, 14½. */
@Composable
internal fun bareTotal(halves: Int): Spoken = total(halves, HalfStrings.Bare) { it.toString() }

/**
 * [halves] half points on an answer button: with the unit, or without it where [units] is false, as
 * the online answers to a double and an automatic double show them (online-game, Interface text);
 * read with it either way.
 */
@Composable
internal fun pointsOnButton(halves: Int, units: Boolean): Spoken = pointsTotal(halves).let {
    if (units) it else Spoken(bareTotal(halves).shown, it.spoken)
}

/** The string [id] with this in it, as shown and as read. */
@Composable
internal fun Spoken.within(@StringRes id: Int) =
    Spoken(stringResource(id, shown), stringResource(id, spoken))

/** The strings one way of writing a total uses for a lone half, and for a number and a half. */
private class HalfStrings(
    @param:StringRes val half: Int,
    @param:StringRes val halfSpoken: Int,
    @param:StringRes val andHalf: Int,
    @param:PluralsRes val andHalfSpoken: Int
) {
    companion object {
        val WithUnit = HalfStrings(
            half = R.string.half_point,
            halfSpoken = R.string.half_point_spoken,
            andHalf = R.string.points_and_half,
            andHalfSpoken = R.plurals.points_and_half_spoken
        )
        val Bare = HalfStrings(
            half = R.string.total_half,
            halfSpoken = R.string.total_half_spoken,
            andHalf = R.string.total_and_half,
            andHalfSpoken = R.plurals.total_and_half_spoken
        )
    }
}

/**
 * A total of [halves] half points: a whole number as [wholeText] writes it, a lone half, or a
 * number and a half from [strings].
 */
@Composable
private fun total(
    halves: Int,
    strings: HalfStrings,
    wholeText: @Composable (Int) -> String
): Spoken {
    val whole = halves / 2
    return when {
        halves % 2 == 0 -> wholeText(whole).let { Spoken(it, it) }
        whole == 0 -> Spoken(stringResource(strings.half), stringResource(strings.halfSpoken))
        else -> Spoken(
            stringResource(strings.andHalf, whole),
            pluralStringResource(strings.andHalfSpoken, whole, whole)
        )
    }
}

internal fun plain(text: String) = Spoken(text, text)

/** A consequence inside the prompt's sentence: “Take: play for 8 points.” */
internal fun lowerFirst(text: String) = text.replaceFirstChar { it.lowercaseChar() }
