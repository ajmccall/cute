package md.alasdair.cute.game

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side

/*
 * The cube as the control on either board (local-game, The cube as the control): what it says
 * and what it does now.
 */

/**
 * The cube's label by its place (`cube`, `cubeFree`, `cubeOffered`, `cubeFinal`): each side by
 * its colour, or, on the online board, [you] by “your side” and “to you”.
 */
@Composable
internal fun cubeLabel(cube: CubeView, you: Side? = null): String {
    val automatic = cube.state == CubeState.Automatic
    return when (val place = cube.place) {
        is CubePlace.Free -> stringResource(
            if (automatic) R.string.cube_free_automatic else R.string.cube_free,
            cube.stake
        )
        is CubePlace.Owned -> if (place.side == you) {
            stringResource(
                if (automatic) R.string.online_cube_yours_automatic else R.string.online_cube_yours,
                cube.stake
            )
        } else {
            stringResource(
                if (automatic) R.string.cube_owned_automatic else R.string.cube_owned,
                cube.stake,
                sideName(place.side)
            )
        }
        CubePlace.Centre -> stringResource(R.string.cube_offered, cube.stake)
        is CubePlace.Final -> when (place.winner) {
            null -> stringResource(
                R.string.cube_final_draw,
                cube.stake,
                pointsTotal(cube.stake).spoken
            )
            you -> stringResource(R.string.online_cube_final_yours, cube.stake)
            else -> stringResource(R.string.cube_final, cube.stake, sideName(place.winner))
        }
    }
}

/**
 * The cube's hint while it does something: to answer the [offerer]'s double in the centre, or
 * to offer the next stake.
 */
@Composable
internal fun cubeHint(cube: CubeView, controls: CubeControls?, offerer: Side): String? = when {
    controls == null -> null
    cube.place == CubePlace.Centre -> stringResource(R.string.cube_answer_hint, sideName(offerer))
    else -> stringResource(R.string.cube_hint, cube.stake * 2)
}

/**
 * What the cube does now: take or decline while the player at the bottom is [answering] an
 * offer in the centre, offer while it is live, and nothing otherwise. A cube dropped near the
 * bottom strip, the answering player's, takes; near the top strip, the offerer's, declines; over
 * the board, offers.
 */
@Composable
internal fun cubeControls(
    cube: CubeView,
    answering: Boolean,
    targets: CubeTargets,
    onOffer: () -> Unit,
    onTake: () -> Unit,
    onDecline: () -> Unit
): CubeControls? {
    val margin = with(LocalDensity.current) { CUBE_DROP_MARGIN.toPx() }
    return when {
        answering -> {
            val take = stringResource(R.string.take)
            val decline = stringResource(R.string.decline)
            CubeControls(
                activateLabel = take,
                activate = onTake,
                actions = listOf(
                    CustomAccessibilityAction(take) { onTake().let { true } },
                    CustomAccessibilityAction(decline) { onDecline().let { true } }
                ),
                dropAt = { point ->
                    when {
                        targets.nearStrip(top = false, point, margin) -> onTake
                        targets.nearStrip(top = true, point, margin) -> onDecline
                        else -> null
                    }
                }
            )
        }
        cube.state == CubeState.Live -> {
            val offer = stringResource(R.string.offer_double)
            CubeControls(
                activateLabel = offer,
                activate = onOffer,
                actions = listOf(CustomAccessibilityAction(offer) { onOffer().let { true } }),
                dropAt = { point -> onOffer.takeIf { targets.overBoard(point) } }
            )
        }
        else -> null
    }
}
