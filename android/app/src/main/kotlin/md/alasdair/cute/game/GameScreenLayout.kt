package md.alasdair.cute.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import md.alasdair.cute.chess.Side
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The cube on a game screen: the [cube] as shown, its [label] and [hint], what it does now,
 * [controls], and the [targets] those measure a drop against.
 */
internal class GameCube(
    val cube: CubeView?,
    val label: String,
    val hint: String?,
    val controls: CubeControls?,
    val targets: CubeTargets
)

/**
 * The band above on a game screen: its [text], the [prompt] it announces when a decision comes
 * to the player at the bottom, [promptOf] what that prompt is about, or null when it leaves focus
 * where it is, its [templates], the tallest things it ever holds, whether a change to it is
 * [announced] whole or only what is read apart under its headline, and a [footer] under it, such
 * as Pass-and-play's ledger, in rows at the largest text sizes.
 */
internal class GameBandAbove(
    val text: BandAboveText,
    val prompt: String?,
    val promptOf: Any?,
    val templates: List<BandAboveText>,
    val announced: Boolean = true,
    val footer: @Composable (rows: Boolean) -> Unit = {}
)

/**
 * The band below on a game screen: as one row under the bottom strip, [row], as tall as
 * [template], the tallest thing it ever holds; and, stacked below the board (local-game#C35),
 * the game actions, [actions], above the band above and what comes to the player, [answers],
 * below it, each as [columns] of full-width buttons at the largest text sizes.
 */
internal class GameBandBelow(
    val template: @Composable () -> Unit,
    val row: @Composable () -> Unit,
    val actions: @Composable (columns: Boolean, modifier: Modifier) -> Unit,
    val answers: @Composable (columns: Boolean, modifier: Modifier) -> Unit
)

/**
 * The game screen both modes share (design: GameScreen; local-game, The game screen): the band
 * above, the top strip, the board in its frame, the bottom strip and the band below, each band
 * as tall as the tallest thing it ever holds, so the board keeps its place in every state
 * (local-game#C30). When the bands can't fit round the full-width board, both stack below it,
 * and the band above is still read first (local-game#C35). The [bottom] side's strip is at the
 * bottom; [strip] draws each, with the cube when it is there. The cube travels between the
 * strips and the centre, and is drawn over the rest while it is dragged. The [board] goes in the
 * frame with the cube in the centre and the [promotion] choice over it; a [confirmation] opens
 * over the board. The game actions, [actionLabels], go full width, one under another, once they
 * no longer fit one row.
 */
@Composable
internal fun GameScreenLayout(
    bottom: Side,
    actionLabels: List<String>,
    cube: GameCube,
    above: GameBandAbove,
    below: GameBandBelow,
    strip: @Composable (
        side: Side,
        twoLines: Boolean,
        cube: (@Composable (Dp) -> Unit)?,
        modifier: Modifier
    ) -> Unit,
    board: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    promotion: @Composable BoxScope.() -> Unit = {},
    confirmation: (@Composable (Modifier) -> Unit)? = null
) {
    val view = cube.cube
    val targets = cube.targets
    var cubeDragging by remember { mutableStateOf(false) }
    val travel = rememberCubeTravel(view)
    val cubeOn: (Side?) -> Boolean = { side ->
        view != null &&
            if (side == null) view.place == CubePlace.Centre else view.place.strip == side
    }
    val cubeControl: @Composable (Dp) -> Unit = { size ->
        if (view != null) {
            CubeControl(
                view,
                size,
                cube.label,
                cube.hint,
                cube.controls,
                Modifier.testTag("cube"),
                hidden = travel.hiding(view.place),
                onDragging = { cubeDragging = it },
                onDrawnAt = { travel.drawn(view.place, it) },
                onLetGo = travel::letGo
            )
        }
    }
    val placedStrip: @Composable (Side, Boolean, Modifier) -> Unit = { side, twoLines, place ->
        strip(
            side,
            twoLines,
            cubeControl.takeIf { cubeOn(side) },
            place.zIndex(if (cubeDragging && cubeOn(side)) 1f else 0f)
        )
    }
    var frameTop by remember { mutableIntStateOf(0) }
    val frame: @Composable () -> Unit = {
        BoardFrame(
            Modifier
                .zIndex(if (cubeDragging && cubeOn(null)) 1f else 0f)
                .onPlaced {
                    frameTop = it.positionInParent().y.roundToInt()
                    targets.frame = it
                }
        ) {
            board()
            if (cubeOn(null)) {
                Box(Modifier.align(Alignment.Center)) { cubeControl(CuteTheme.sizes.cubeCentre) }
            }
            promotion()
        }
    }
    val heading = Modifier.bandHeading(
        above.text,
        above.prompt,
        above.promptOf,
        above.announced
    )
    val aboveTemplates = above.templates.map { text ->
        @Composable { BandAboveContent(text, footer = { above.footer(false) }) }
    }
    val spacing = CuteTheme.spacing
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewport = maxHeight
        // The largest-text layout (two-line strips, full-width actions) starts where the three
        // game actions no longer fit one row.
        val columns = actionsNeedColumn(actionLabels, maxWidth)
        StackWhenTight(
            viewport,
            columns,
            bands = listOf({ TallestOf(aboveTemplates) {} }, below.template)
        ) { stacked ->
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                val topStrip = Modifier
                    .padding(bottom = spacing.space1)
                    .onPlaced { targets.top = it }
                val bottomStrip = Modifier
                    .padding(top = spacing.space1)
                    .onPlaced { targets.bottom = it }
                if (stacked) {
                    // The band above sits below the actions, and is still read first.
                    Column(
                        Modifier
                            .onPlaced { travel.content = it }
                            .semantics { isTraversalGroup = true }
                    ) {
                        placedStrip(bottom.opponent, columns, topStrip)
                        frame()
                        placedStrip(bottom, columns, bottomStrip)
                        below.actions(
                            columns,
                            Modifier.padding(
                                start = spacing.space3,
                                end = spacing.space3,
                                top = spacing.space2
                            )
                        )
                        BandAboveContent(
                            above.text,
                            Modifier.semantics {
                                isTraversalGroup = true
                                traversalIndex = -1f
                            },
                            heading = heading,
                            stacked = true,
                            announcesUnder = !above.announced,
                            footer = { above.footer(columns) }
                        )
                        below.answers(
                            columns,
                            Modifier.padding(
                                start = spacing.space3,
                                end = spacing.space3,
                                top = spacing.space4,
                                bottom = spacing.space4
                            )
                        )
                    }
                } else {
                    GameColumn(viewport, Modifier.onPlaced { travel.content = it }) {
                        TallestOf(aboveTemplates) {
                            BandAboveContent(
                                above.text,
                                heading = heading,
                                announcesUnder = !above.announced,
                                footer = { above.footer(false) }
                            )
                        }
                        placedStrip(bottom.opponent, false, topStrip)
                        frame()
                        placedStrip(bottom, false, bottomStrip)
                        below.row()
                    }
                }
                travel.InTransit()
                confirmation?.invoke(
                    Modifier
                        .offset { IntOffset(0, frameTop + CONFIRM_BELOW_FRAME_TOP.roundToPx()) }
                        .padding(horizontal = spacing.space6)
                )
            }
        }
    }
}
