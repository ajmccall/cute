package md.alasdair.cute.game

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.sqrt
import md.alasdair.cute.R
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.ui.components.designDash
import md.alasdair.cute.ui.theme.CuteTheme
import md.alasdair.cute.ui.theme.IbmPlexMono

/**
 * The 64 squares inside a `rule-strong` ink rule (design: Board), drawn with [bottomSide]'s
 * pieces nearest the player. Each square is one accessible button named by its coordinate and
 * occupant; selection, legal destinations and the king in [check] are marked by shape in ink,
 * never by colour alone. The two squares of the [lastMove], given online only, are shaded.
 * [summary], when given, is the board's one description of the position for screen readers, read
 * before the squares. A [locked] board takes the `board-dim` wash. When [enabled] is false the
 * board can't be played. The squares of a move sent but not yet confirmed, [unconfirmed], are
 * marked as not confirmed.
 *
 * A piece with legal moves, [movesFrom] its square, can also be dragged to make one, through the
 * same [onSquareTapped] and [onSelectionCleared] ([dragsPieces]). While it is dragged its square
 * is empty, and the square under the finger is ringed when letting go there would make a move.
 *
 * Online, a board can also step through the game's moves: the pieces slide over the last [step]
 * that brought it to [position]. [actions] are the board's own for screen readers.
 */
@Composable
fun ChessBoard(
    position: Position,
    bottomSide: Side,
    selection: Square?,
    destinations: Set<Square>,
    enabled: Boolean,
    onSquareTapped: (Square) -> Unit,
    modifier: Modifier = Modifier,
    lastMove: Move? = null,
    check: Square? = null,
    locked: Boolean = false,
    summary: String? = null,
    unconfirmed: Set<Square> = emptySet(),
    movesFrom: (Square) -> List<Move> = { emptyList() },
    onSelectionCleared: () -> Unit = {},
    step: BoardStep? = null,
    actions: List<CustomAccessibilityAction> = emptyList()
) {
    val colors = CuteTheme.colors
    val drag = rememberPieceDrag(selection)
    val slide = rememberPieceSlide(step, position)
    val sliding = slide?.piecesOn(position).orEmpty()
    val described = if (summary != null) {
        // A screen reader offers actions only on what it stops at, and it stops at a node that
        // holds others only if that node merges them. The squares stay items of their own.
        Modifier.semantics(mergeDescendants = actions.isNotEmpty()) {
            contentDescription = summary
            if (actions.isNotEmpty()) customActions = actions
        }
    } else {
        Modifier
    }
    BoxWithConstraints(
        modifier
            .aspectRatio(1f)
            .testTag("board")
            .then(described)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
            .padding(CuteTheme.borders.ruleStrong)
            .dragsPieces(
                drag,
                position,
                bottomSide,
                enabled,
                movesFrom,
                onSquareTapped,
                onSelectionCleared
            )
    ) {
        val squareSize = maxWidth / 8
        Column(Modifier.fillMaxSize()) {
            for (row in 0..7) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (column in 0..7) {
                        val square = squareAt(column, row, bottomSide)
                        BoardSquare(
                            square = square,
                            piece = position[square],
                            lifted = drag.empties(square, selection) ||
                                sliding.any { it.to == square },
                            marks = SquareMarks(
                                selected = square == selection,
                                underFinger = square == drag.over,
                                destination = square in destinations,
                                lastMove = square == lastMove?.from || square == lastMove?.to,
                                check = square == check,
                                unconfirmed = square in unconfirmed,
                                rank = column == 0,
                                file = row == 7
                            ),
                            enabled = enabled,
                            size = squareSize,
                            onClick = { onSquareTapped(square) },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
            }
        }
        if (slide != null) {
            sliding.forEach { SlidingPieceImage(it, slide::way, bottomSide, squareSize) }
        }
        // A prompt's wash fades in over 150 ms (design: Motion); the board itself never moves.
        val wash by animateFloatAsState(if (locked) 1f else 0f, tween(150), label = "wash")
        if (wash > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = wash }.background(colors.boardDim))
        }
        drag.liftedFrom(selection)?.let(position::get)?.let {
            DraggedPiece(drag, it, bottomSide, squareSize)
        }
    }
}

/** A piece's size on its square, as a fraction of the square. */
internal const val PIECE_SIZE = 0.9f

/** What a square shows besides its piece, and whether it carries a rank or file coordinate. */
private data class SquareMarks(
    val selected: Boolean,
    val underFinger: Boolean,
    val destination: Boolean,
    val lastMove: Boolean,
    val check: Boolean,
    val unconfirmed: Boolean,
    val rank: Boolean,
    val file: Boolean
)

@Composable
private fun BoardSquare(
    square: Square,
    piece: Piece?,
    lifted: Boolean,
    marks: SquareMarks,
    enabled: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val occupant =
        piece?.let { stringResource(it.nameRes) } ?: stringResource(R.string.square_empty)
    val label = stringResource(R.string.square, square.name, occupant)
    val states = listOfNotNull(
        stringResource(R.string.square_selected).takeIf { marks.selected },
        stringResource(R.string.legal_destination).takeIf { marks.destination },
        stringResource(R.string.in_check).takeIf { marks.check },
        stringResource(R.string.online_not_confirmed).takeIf { marks.unconfirmed }
    )
    val markColor = colors.ink.copy(alpha = 0.55f)
    val lastMoveWash = colors.ink.copy(alpha = 0.1f)
    Box(
        modifier
            .background(if (square.isLight) colors.boardLight else colors.boardDark)
            .then(if (marks.lastMove) Modifier.background(lastMoveWash) else Modifier)
            .then(if (marks.check) Modifier.checkHatch() else Modifier)
            .testTag("square-${square.name}")
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (states.isNotEmpty()) stateDescription = states.joinToString(", ")
            },
        contentAlignment = Alignment.Center
    ) {
        Coordinates(square, marks, size)
        if (piece != null && !lifted) PieceImage(piece, Modifier.fillMaxSize(PIECE_SIZE))
        val ringed = marks.selected || marks.underFinger
        if (ringed) Box(Modifier.fillMaxSize().border(3.dp, colors.ink))
        if (marks.unconfirmed) Box(Modifier.fillMaxSize().unconfirmedMark())
        if (marks.destination) {
            if (piece == null) {
                Box(Modifier.fillMaxSize(0.28f).background(markColor, CircleShape))
            } else {
                Box(Modifier.fillMaxSize(0.9f).border(3.dp, markColor, CircleShape))
            }
        }
    }
}

/** The rank at the left column's top left and the file at the bottom row's bottom right. */
@Composable
private fun Coordinates(square: Square, marks: SquareMarks, size: Dp) {
    if (!marks.rank && !marks.file) return
    // The square ÷ 4.25, never under 9, sized to the square rather than the font scale.
    val fontSize = with(LocalDensity.current) { maxOf(size / 4.25f, 9.dp).toSp() }
    val style = TextStyle(
        fontFamily = IbmPlexMono,
        fontWeight = FontWeight.SemiBold,
        fontSize = fontSize,
        lineHeight = 1.em
    )
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        if (marks.rank) {
            Text(
                "${square.rank + 1}",
                Modifier.align(Alignment.TopStart).padding(start = 3.dp, top = 2.dp),
                style = style,
                color = CuteTheme.colors.ink
            )
        }
        if (marks.file) {
            Text(
                "${'a' + square.file}",
                Modifier.align(Alignment.BottomEnd).padding(end = 3.dp, bottom = 2.dp),
                style = style,
                color = CuteTheme.colors.ink
            )
        }
    }
}

/**
 * The check mark (Board marks): the square hatched at 135° in ink at 45%, 2 wide every 7, with
 * a 2 ink rule inside its edge.
 */
@Composable
private fun Modifier.checkHatch(): Modifier {
    val ink = CuteTheme.colors.ink
    return clipToBounds().drawWithContent {
        val line = 2.dp.toPx()
        val step = 7.dp.toPx() * sqrt(2f)
        var c = step / 2
        while (c < size.width + size.height) {
            drawLine(ink.copy(alpha = 0.45f), Offset(c, 0f), Offset(0f, c), line)
            c += step
        }
        drawRect(
            ink,
            topLeft = Offset(line / 2, line / 2),
            size = Size(size.width - line, size.height - line),
            style = Stroke(line)
        )
        drawContent()
    }
}

/** The unconfirmed mark (Board marks): a 2 dashed ink square, inset 3. */
@Composable
private fun Modifier.unconfirmedMark(): Modifier {
    val ink = CuteTheme.colors.ink
    return drawBehind {
        val line = 2.dp.toPx()
        val inset = 3.dp.toPx() + line / 2
        drawRect(
            ink,
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            style = Stroke(line, pathEffect = designDash())
        )
    }
}

/**
 * A piece as the design system draws it (assets/Pieces), hidden from accessibility services:
 * what contains it describes the piece.
 */
@Composable
fun PieceImage(piece: Piece, modifier: Modifier = Modifier) {
    Image(
        painterResource(piece.drawable),
        contentDescription = null,
        modifier = modifier.clearAndSetSemantics {}
    )
}

@get:DrawableRes
private val Piece.drawable: Int
    get() = when (side) {
        Side.White -> when (type) {
            PieceType.King -> R.drawable.piece_white_king
            PieceType.Queen -> R.drawable.piece_white_queen
            PieceType.Rook -> R.drawable.piece_white_rook
            PieceType.Bishop -> R.drawable.piece_white_bishop
            PieceType.Knight -> R.drawable.piece_white_knight
            PieceType.Pawn -> R.drawable.piece_white_pawn
        }
        Side.Black -> when (type) {
            PieceType.King -> R.drawable.piece_black_king
            PieceType.Queen -> R.drawable.piece_black_queen
            PieceType.Rook -> R.drawable.piece_black_rook
            PieceType.Bishop -> R.drawable.piece_black_bishop
            PieceType.Knight -> R.drawable.piece_black_knight
            PieceType.Pawn -> R.drawable.piece_black_pawn
        }
    }

/** The piece's name, as a square and the board's summary say it: "White pawn". */
@get:StringRes
internal val Piece.nameRes: Int
    get() = when (side) {
        Side.White -> when (type) {
            PieceType.King -> R.string.white_king
            PieceType.Queen -> R.string.white_queen
            PieceType.Rook -> R.string.white_rook
            PieceType.Bishop -> R.string.white_bishop
            PieceType.Knight -> R.string.white_knight
            PieceType.Pawn -> R.string.white_pawn
        }
        Side.Black -> when (type) {
            PieceType.King -> R.string.black_king
            PieceType.Queen -> R.string.black_queen
            PieceType.Rook -> R.string.black_rook
            PieceType.Bishop -> R.string.black_bishop
            PieceType.Knight -> R.string.black_knight
            PieceType.Pawn -> R.string.black_pawn
        }
    }

@Preview(widthDp = 360)
@Composable
private fun ChessBoardPreview() {
    CuteTheme {
        ChessBoard(
            position = Position.Opening,
            bottomSide = Side.White,
            selection = Square.of("g1"),
            destinations = setOf(Square.of("f3"), Square.of("h3")),
            enabled = true,
            onSquareTapped = {},
            check = Square.of("e1")
        )
    }
}
