package md.alasdair.cute.game

import md.alasdair.cute.chess.Side

/*
 * The doubling cube as both boards show it: its stake, place and state, which each mode works
 * out from its own game, and who took the last double.
 */

/** The doubling cube: its [stake] as shown, where it sits and how it stands. */
data class CubeView(val stake: Int, val place: CubePlace, val state: CubeState)

sealed interface CubePlace {
    /** Before the first take, on the strip of the [side] to move. */
    data class Free(val side: Side) : CubePlace

    /** After a take, on the next doubler's strip. */
    data class Owned(val side: Side) : CubePlace

    /** Offered, in the centre of the board at the next stake. */
    data object Centre : CubePlace

    /** The final stake on [side]'s strip: the [winner]'s, or where it was after a draw. */
    data class Final(val side: Side, val winner: Side?) : CubePlace
}

/**
 * How the cube stands: [Offered] waits for this phone's answer, and [Waiting] is the same offer on
 * an online phone that can't answer it now: its player made the offer, the game isn't confirmed, or
 * a confirmation is open.
 */
enum class CubeState { Held, Live, Offered, Waiting, Automatic }

/** The strip the cube sits on, or null while it is in the centre. */
val CubePlace.strip: Side? get() = when (this) {
    is CubePlace.Free -> side
    is CubePlace.Owned -> side
    is CubePlace.Final -> side
    CubePlace.Centre -> null
}

/** `took`: the [taker] took the double, now at [stake]. */
data class Took(val taker: Side, val stake: Int)
