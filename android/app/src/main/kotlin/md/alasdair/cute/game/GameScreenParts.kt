package md.alasdair.cute.game

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MaterialAdvantage
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.components.tapGuarded
import md.alasdair.cute.ui.theme.CuteTheme

/*
 * The parts of the game screen that Pass-and-play and the online board share (design:
 * GameScreen, PlayerStrip, Captures, Board): the column that keeps the board in place, the
 * player strips, the board's frame and the promotion choice on the board.
 */

/**
 * The game screen's parts, top to bottom: the first, the band above, takes whatever height the
 * [viewport] leaves, so on a tall screen the extra goes above and the rest sit lower; when
 * nothing is left the screen scrolls (design: Layout specification, other heights).
 */
@Composable
internal fun GameColumn(
    viewport: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val fixed = Constraints(minWidth = width, maxWidth = width)
        val rest = measurables.drop(1).map { it.measure(fixed) }
        val spare = (viewport.roundToPx() - rest.sumOf { it.height }).coerceAtLeast(0)
        val above = measurables.first().measure(fixed.copy(minHeight = spare))
        val placeables = listOf(above) + rest
        layout(width, placeables.sumOf { it.height }) {
            var y = 0
            placeables.forEach {
                it.place(0, y)
                y += it.height
            }
        }
    }
}

/**
 * A player strip (design: PlayerStrip): [side]'s colour, its [name], online the player's match
 * [score] after it behind a rule, the pieces it has [captures]d and its material [advantage]
 * when it leads, the [tag] when it has one, online the player's [clock], and the cube's place,
 * whose last 40 belong to the cube, empty or not. Screen readers hear the name as [nameSpoken],
 * which says the score too.
 * Captures tighten to the room there is. Beside a [clock] they hide instead while they and the tag
 * don't both fit (online-game#C38), and an online opponent's give way as [besideName] says to
 * their name, which has a [shortName], without their colour, for when [name] doesn't fit on one
 * line (online-game#C32).
 * In [twoLines], at the largest text sizes, the score, the captures, the tag and the clock go on a
 * second line, kept whether or not they're shown, so the first capture or a tag can't move the
 * board or the game actions (design: Largest text sizes). It is wide enough for a full strip with
 * its pieces tightened, so the captures need no line of their own (online-game#C40). A tag that
 * doesn't fit there beside the clock is left out.
 */
@Composable
internal fun GameStrip(
    side: Side,
    name: String,
    captures: Captures,
    advantage: MaterialAdvantage?,
    tag: String?,
    cube: (@Composable (Dp) -> Unit)?,
    modifier: Modifier = Modifier,
    nameSpoken: String = name,
    shortName: String? = null,
    twoLines: Boolean = false,
    score: String? = null,
    clock: (@Composable () -> Unit)? = null
) {
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    val swatch: @Composable () -> Unit = { SideSwatch(side, STRIP_SWATCH) }
    val nameText: @Composable (Modifier) -> Unit = { nameModifier ->
        if (shortName == null) {
            StripName(name, nameSpoken, nameModifier)
        } else {
            val layout = nameLayout(name)
            BoxWithConstraints(nameModifier) {
                val fits = layout(Constraints.Infinity).size.width <= constraints.maxWidth
                StripName(if (fits) name else shortName, nameSpoken)
            }
        }
    }
    val cubePlace: @Composable () -> Unit = {
        Box(Modifier.size(CuteTheme.sizes.cubeStrip), contentAlignment = Alignment.Center) {
            cube?.invoke(CuteTheme.sizes.cubeStrip)
        }
    }
    // Beside a clock, captures that don't fit with the tag wait until it goes.
    val besideTag = if (clock != null && tag != null) Modifier.wholeOrHidden() else Modifier
    val strip = modifier
        .fillMaxWidth()
        .padding(horizontal = CuteTheme.spacing.space3)
        .testTag("strip-${side.name}")
    if (twoLines) {
        Column(strip) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = CuteTheme.sizes.stripH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = gap
            ) {
                swatch()
                nameText(Modifier.weight(1f))
                cubePlace()
            }
            TallestOf(
                templates = listOf { StripTag(TAG_TEMPLATE) },
                modifier = Modifier.heightIn(min = STRIP_SECOND_LINE)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = gap
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = gap
                    ) {
                        StripScore(score, side)
                        StripCaptures(
                            captures,
                            advantage,
                            side,
                            Modifier.weight(1f).then(besideTag)
                        )
                        tag?.let {
                            StripTag(it, if (clock == null) Modifier else Modifier.wholeOrHidden())
                        }
                    }
                    clock?.invoke()
                }
            }
        }
        return
    }
    Row(
        strip.heightIn(min = CuteTheme.sizes.stripH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = gap
    ) {
        swatch()
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = gap
        ) {
            nameText(if (shortName == null) Modifier else Modifier.weight(1f, fill = false))
            StripScore(score, side)
            StripCaptures(
                captures,
                advantage,
                side,
                if (shortName == null) {
                    Modifier.weight(1f).then(besideTag)
                } else {
                    Modifier.besideName(nameLayout(name), nameLayout(shortName))
                }
            )
        }
        tag?.let { StripTag(it) }
        clock?.invoke()
        cubePlace()
    }
}

/** A strip's name as [shown], in capitals, and read as [spoken]. */
@Composable
private fun StripName(shown: String, spoken: String, modifier: Modifier = Modifier) {
    Text(
        shown.uppercase(LocalConfiguration.current.locales[0]),
        modifier.semantics { contentDescription = spoken },
        style = CuteTheme.type.label,
        color = CuteTheme.colors.ink
    )
}

/** [side]'s match [score] behind its rule, or nothing without one. The name says it aloud. */
@Composable
private fun StripScore(score: String?, side: Side) {
    if (score == null) return
    val ink = CuteTheme.colors.ink
    val rule = CuteTheme.borders.rule
    Text(
        score,
        Modifier
            .testTag("score-${side.name}")
            .semantics { hideFromAccessibility() }
            .drawBehind { drawRect(ink, Offset.Zero, Size(rule.toPx(), size.height)) }
            .padding(start = CuteTheme.spacing.space2),
        style = CuteTheme.type.number,
        color = ink,
        maxLines = 1
    )
}

/**
 * The pieces [side] has captured, tightened to the room there is, then its lead when the
 * [advantage] is its own.
 */
@Composable
private fun StripCaptures(
    captures: Captures,
    advantage: MaterialAdvantage?,
    side: Side,
    modifier: Modifier = Modifier
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CapturedPieces(captures, side, Modifier.weight(1f, fill = false))
        advantage?.takeIf { it.side == side }?.let { Advantage(it) }
    }
}

/** A strip's [name] as laid out in a width, to tell what it leaves room for beside it. */
@Composable
private fun nameLayout(name: String): (maxWidth: Int) -> TextLayoutResult {
    val measurer = rememberTextMeasurer()
    val shown = name.uppercase(LocalConfiguration.current.locales[0])
    val style = CuteTheme.type.label
    return { measurer.measure(shown, style, constraints = Constraints(maxWidth = it)) }
}

/**
 * How the opponent's captures share a line with the name before them (online-game#C32), as the
 * first of these that fits: beside the [full] name on one line, at normal spacing; beside the
 * [short] one on one line, tightened as far as it needs; beside the short one on two lines, at
 * normal spacing; or hidden.
 */
@Composable
private fun Modifier.besideName(
    full: (maxWidth: Int) -> TextLayoutResult,
    short: (maxWidth: Int) -> TextLayoutResult
): Modifier {
    val gap = CuteTheme.spacing.space2
    return layout { captures, constraints ->
        val room = constraints.maxWidth - gap.roundToPx()
        val normal = captures.maxIntrinsicWidth(constraints.maxHeight)
        val besideShort = room - short(Constraints.Infinity).size.width
        val width = when {
            full(Constraints.Infinity).size.width + normal <= room -> normal
            captures.minIntrinsicWidth(constraints.maxHeight) <= besideShort ->
                minOf(normal, besideShort)
            normal < room && short(room - normal).lineCount <= 2 -> normal
            else -> return@layout layout(0, 0) {}
        }
        val placeable = captures.measure(Constraints(maxWidth = width))
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

/** Shows what this holds at its normal width, or, when there isn't room for that, nothing. */
private fun Modifier.wholeOrHidden() = layout { measurable, constraints ->
    if (measurable.maxIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth) {
        layout(constraints.minWidth, constraints.minHeight) {}
    } else {
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(maxOf(placeable.width, constraints.minWidth), placeable.height) {
            placeable.placeRelative(0, 0)
        }
    }
}

/** The swatch's size on a strip (design: PlayerStrip). */
private val STRIP_SWATCH = 10.dp

/**
 * A side's colour as the design draws it: a square of [side]'s colour in a `rule-strong` ink
 * border, [size] across, on a strip or beside a Seat outside a game.
 */
@Composable
internal fun SideSwatch(side: Side, size: Dp, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    Box(
        modifier
            .size(size)
            .background(if (side == Side.White) colors.white else colors.ink)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
    )
}

/** The strip's second line at the largest text sizes (design: Largest text sizes). */
private val STRIP_SECOND_LINE = 40.dp

/** Any one-line tag: the second line keeps a tag's height whether or not one is shown. */
private const val TAG_TEMPLATE = "M"

/** A strip's tag, such as To move (design: PlayerStrip, tag). */
@Composable
private fun StripTag(text: String, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    CapsLabel(
        text,
        modifier.background(colors.ink).padding(horizontal = 7.dp, vertical = 3.dp),
        color = colors.onInk
    )
}

/**
 * The opponent's pieces [side] has captured (design: Captures), as piece icons grouped by kind,
 * pawn to queen, the same kind overlapping, with no count; announced as text with counts. Without
 * room for that they all overlap more, down to one piece's width.
 */
@Composable
internal fun CapturedPieces(captures: Captures, side: Side, modifier: Modifier = Modifier) {
    val pieces = captures.of(side)
    val groups = capturedKinds.mapNotNull { (type, plural) ->
        pieces.count { it == type }.takeIf { it > 0 }?.let { Triple(type, plural, it) }
    }
    val name = sideName(side)
    val spoken = if (groups.isEmpty()) {
        stringResource(R.string.no_captures, name)
    } else {
        val kinds = groups.map { (_, plural, count) -> pluralStringResource(plural, count, count) }
        stringResource(
            R.string.captures,
            name,
            kinds.joinToString(stringResource(R.string.captures_separator))
        )
    }
    val size = if (pieces.size > 8) {
        CuteTheme.sizes.capturePieceSmall
    } else {
        CuteTheme.sizes.capturePiece
    }
    // The same kind overlaps by 10 at 22; the next kind starts 2 before the last one ends.
    val step = size * (12f / 22f)
    val offsets = buildList {
        var x = 0.dp
        groups.forEachIndexed { index, (_, _, count) ->
            if (index > 0) x += size - 2.dp
            repeat(count) { i ->
                if (i > 0) x += step
                add(x)
            }
        }
    }
    val kinds = groups.flatMap { (type, _, count) -> List(count) { type } }
    Layout(
        content = { kinds.forEach { PieceImage(Piece(side.opponent, it), Modifier.size(size)) } },
        modifier = modifier
            .testTag("captures-${side.name}")
            .clearAndSetSemantics { contentDescription = spoken },
        measurePolicy = CapturedPiecesLayout(size, offsets)
    )
}

/**
 * Pieces [size] across at their [offsets], or, with less room than that takes, at the same share
 * of each: the most they take is their width at those, and the least is one piece's.
 */
private data class CapturedPiecesLayout(val size: Dp, val offsets: List<Dp>) : MeasurePolicy {
    // With none, a sliver keeps the announcement's place in the strip without drawing anything.
    private val most = offsets.lastOrNull()?.plus(size) ?: 1.dp
    private val least = if (offsets.isEmpty()) 1.dp else size

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints
    ): MeasureResult {
        val width = constraints.constrainWidth(most.roundToPx())
        val one = least.roundToPx()
        val spare = most.roundToPx() - one
        val share = if (spare > 0) ((width - one) / spare.toFloat()).coerceIn(0f, 1f) else 1f
        val pieces = measurables.map { it.measure(Constraints()) }
        return layout(width, size.roundToPx()) {
            pieces.forEachIndexed { index, piece ->
                piece.placeRelative((offsets[index] * share).roundToPx(), 0)
            }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int
    ) = least.roundToPx()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int
    ) = most.roundToPx()
}

/** The kinds a side can capture, in the order they are shown and announced. */
private val capturedKinds = listOf(
    PieceType.Pawn to R.plurals.captured_pawns,
    PieceType.Knight to R.plurals.captured_knights,
    PieceType.Bishop to R.plurals.captured_bishops,
    PieceType.Rook to R.plurals.captured_rooks,
    PieceType.Queen to R.plurals.captured_queens
)

/** +N after the captures of the side ahead in material: never in point units. */
@Composable
private fun Advantage(advantage: MaterialAdvantage) {
    val spoken =
        stringResource(R.string.advantage_spoken, sideName(advantage.side), advantage.amount)
    Text(
        stringResource(R.string.advantage, advantage.amount),
        style = CuteTheme.type.number,
        color = CuteTheme.colors.ink,
        modifier = Modifier
            .testTag("advantage-${advantage.side.name}")
            .semantics { contentDescription = spoken }
    )
}

/**
 * The board's frame (design: Board): 6 of ink on every side, running the full screen width,
 * with hinge marks at its middle, round [content].
 */
@Composable
internal fun BoardFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = CuteTheme.colors
    val edge = CuteTheme.sizes.frameEdge
    val hinge = CuteTheme.borders.ruleStrong
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(colors.ink)
            .drawBehind {
                val mark = Size(edge.toPx(), hinge.toPx())
                val y = size.height / 2 - mark.height / 2
                drawRect(colors.frameHinge, Offset(0f, y), mark)
                drawRect(colors.frameHinge, Offset(size.width - mark.width, y), mark)
            }
            .padding(edge),
        content = content
    )
}

/** What a confirmation over the board says: its eyebrow, question, consequence and action. */
internal class ConfirmText(
    val eyebrow: String,
    val question: String,
    val consequence: String?,
    val action: String
)

/**
 * The resign confirmation on either board (`confirmResign`): [side] resigns at [stake], with
 * the match consequence when the opponent's award [endsMatch].
 */
@Composable
internal fun resignConfirmText(side: Side, stake: Int, endsMatch: Boolean) = ConfirmText(
    stringResource(R.string.resign),
    stringResource(R.string.confirm_resign, sideName(side)),
    stringResource(
        if (endsMatch) {
            R.string.confirm_resign_consequence_match
        } else {
            R.string.confirm_resign_consequence
        },
        sideName(side.opponent),
        points(stake)
    ),
    stringResource(R.string.resign)
)

/**
 * A confirmation over the board (design: ConfirmDialog): a `white` panel in a `rule-strong` ink
 * rule, the [text]'s eyebrow naming the action, its question in `decision` and consequence in
 * `body`, then the action, [onConfirm], and the way back, Keep playing, [onCancel]. Screen
 * readers get it as a pane named by its question. It is placed by its caller over the board,
 * never where the tapped control was; Back closes it there.
 */
@Composable
internal fun ConfirmPanel(
    text: ConfirmText,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .testTag("confirmation")
            .semantics { paneTitle = text.question }
            .background(colors.white)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
            .padding(CuteTheme.spacing.space4),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CapsLabel(text.eyebrow)
        Text(
            text.question,
            Modifier.semantics { heading() },
            style = CuteTheme.type.decision,
            color = colors.ink
        )
        text.consequence?.let { Text(it, style = CuteTheme.type.body, color = colors.ink) }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
        ) {
            NextStepButton(
                text.action,
                onConfirm,
                Modifier.weight(1f).fillMaxHeight().testTag("confirm-action"),
                minHeight = CuteTheme.sizes.tapMin
            )
            ActionButton(
                stringResource(R.string.keep_playing),
                onCancel,
                Modifier.weight(1f).fillMaxHeight().testTag("keep-playing")
            )
        }
    }
}

/** A confirmation's top, 104 below the board frame's top (design: Layout specification). */
internal val CONFIRM_BELOW_FRAME_TOP = 104.dp

/**
 * The promotion choice on the board (design: Board, promotion): a white picker over the
 * promotion file, four squares tall from the promotion [square], queen to knight in the
 * mover's [side], each at least the 48 dp touch target, with [bottom] at the board's bottom.
 */
@Composable
internal fun PromotionChoice(
    square: Square,
    side: Side,
    bottom: Side,
    modifier: Modifier = Modifier,
    onChosen: (PieceType) -> Unit
) {
    val colors = CuteTheme.colors
    val inset = CuteTheme.spacing.space1
    val hairline = CuteTheme.borders.hairline
    BoxWithConstraints(modifier.fillMaxSize().padding(CuteTheme.borders.ruleStrong)) {
        val squareSize = maxWidth / 8
        val column = if (bottom == Side.White) square.file else 7 - square.file
        val fromTop = (bottom == Side.White) == (square.rank == 7)
        val choice = maxOf(squareSize, CuteTheme.sizes.tapMin)
        val pickerHeight = choice * 4 + inset * 2
        val x = (squareSize * column + (squareSize - choice) / 2 - inset)
            .coerceIn(0.dp, maxWidth - choice - inset * 2)
        val y = if (fromTop) 0.dp else maxHeight - pickerHeight
        Column(
            Modifier
                .offset(x = x, y = y)
                .width(choice + inset * 2)
                .background(colors.white)
                .border(CuteTheme.borders.ruleStrong, colors.ink)
                .padding(inset)
                .testTag("promotion")
        ) {
            val choices = if (fromTop) promotionChoices else promotionChoices.reversed()
            choices.forEachIndexed { index, (type, label) ->
                val name = stringResource(label)
                Box(
                    Modifier
                        .size(choice)
                        .drawBehind {
                            if (index < choices.lastIndex) {
                                drawRect(
                                    colors.ruleFaint,
                                    Offset(0f, size.height - hairline.toPx()),
                                    Size(size.width, hairline.toPx())
                                )
                            }
                        }
                        .tapGuarded()
                        .clickable(role = Role.Button) { onChosen(type) }
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center
                ) {
                    PieceImage(Piece(side, type), Modifier.size(squareSize * 0.9f))
                }
            }
        }
    }
}

private val promotionChoices = listOf(
    PieceType.Queen to R.string.queen,
    PieceType.Rook to R.string.rook,
    PieceType.Bishop to R.string.bishop,
    PieceType.Knight to R.string.knight
)

/** The name of a promotion piece [type], as the promotion choice labels it. */
internal fun promotionName(type: PieceType): Int =
    promotionChoices.first { it.first == type }.second

@Preview(widthDp = 360)
@Composable
private fun GameStripPreview() {
    CuteTheme {
        Column(Modifier.background(CuteTheme.colors.paper)) {
            GameStrip(
                Side.Black,
                "Bartholomew Ashworth is Black",
                Captures(white = emptyList(), black = listOf(PieceType.Pawn, PieceType.Knight)),
                MaterialAdvantage(Side.Black, 4),
                tag = "To move",
                cube = null,
                shortName = "Bartholomew Ashworth"
            )
            GameStrip(Side.White, "White", Captures.None, null, tag = null, cube = null)
        }
    }
}

@Preview(widthDp = 360)
@Composable
private fun CapturedPiecesPreview() {
    CuteTheme {
        Box(Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3)) {
            CapturedPieces(
                Captures(
                    white = listOf(PieceType.Pawn, PieceType.Pawn, PieceType.Knight),
                    black = emptyList()
                ),
                Side.White
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun BoardFramePreview() {
    CuteTheme {
        BoardFrame {
            ChessBoard(
                position = Position.Opening,
                bottomSide = Side.White,
                selection = null,
                destinations = emptySet(),
                enabled = true,
                onSquareTapped = {},
                modifier = Modifier.fillMaxSize()
            )
            PromotionChoice(Square.of("e8"), Side.White, Side.White) {}
        }
    }
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun ConfirmPanelPreview() {
    CuteTheme {
        Box(Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space6)) {
            ConfirmPanel(
                ConfirmText(
                    eyebrow = "Resign",
                    question = "Resign as White?",
                    consequence = "Black wins 2 points.",
                    action = "Resign"
                ),
                onConfirm = {},
                onCancel = {}
            )
        }
    }
}
