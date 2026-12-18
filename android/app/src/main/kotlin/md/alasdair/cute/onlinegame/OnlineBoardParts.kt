package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardStatus
import md.alasdair.cute.localgame.Spoken
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.localgame.data.MaterialAdvantage
import md.alasdair.cute.localgame.points
import md.alasdair.cute.localgame.pointsTotal
import md.alasdair.cute.localgame.sideName
import md.alasdair.cute.localgame.statusSentence
import md.alasdair.cute.ui.theme.CuteTheme

/*
 * The online board's status, captures and promotion choice, as they were before the redesign.
 * Pass-and-play has its own game screen (localgame/BoardScreen.kt); the online board takes the
 * redesigned components when it is rebuilt (#189).
 */

/**
 * The online board's status: the game's result, who must answer a double, or whose turn or
 * check it is, as a heading announced as it changes. A finished game with an [award] also shows
 * each player's award, spoken with "half a point" for ½ point.
 */
@Composable
internal fun GameStatus(status: BoardStatus, award: MatchScore?, modifier: Modifier = Modifier) {
    val headline = statusText(status)
    val awarded = award?.let { score ->
        (status as? BoardStatus.Finished)?.let { awardText(it.result.winner, score) }
    }
    val spoken = awarded?.let {
        stringResource(R.string.status_with_award, headline, awarded.spoken)
    }
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .testTag("status")
            .semantics(mergeDescendants = true) {
                heading()
                liveRegion = LiveRegionMode.Polite
                if (spoken != null) contentDescription = spoken
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(headline, style = MaterialTheme.typography.headlineSmall)
        if (awarded != null) Text(awarded.shown, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * What a finished game awards each player, the [winner] or both on a draw: as shown, and as a
 * screen reader speaks it.
 */
@Composable
private fun awardText(winner: Side?, award: MatchScore): Spoken {
    val each = pointsTotal(if (winner == Side.Black) award.blackHalves else award.whiteHalves)
    if (winner == null) {
        return Spoken(
            stringResource(R.string.draw_award, each.shown),
            stringResource(R.string.draw_award, each.spoken)
        )
    }
    val text = stringResource(R.string.win_award, sideName(winner), each.shown)
    return Spoken(text, text)
}

/**
 * Who may offer the next double on their own turn: no one at the maximum stake, otherwise the
 * next doubler once a double has been taken, or either player before that.
 */
@Composable
internal fun rightToOffer(stake: Int, nextDoubler: Side?): String = when {
    stake >= DoublingCube.MAX_STAKE -> stringResource(R.string.double_right_max)
    nextDoubler == null -> stringResource(R.string.double_right_either)
    else -> stringResource(R.string.double_right_only, sideName(nextDoubler))
}

/**
 * The opponent's pieces [side] has captured in this game, grouped by kind with a count, and
 * the material [advantage] beside them when [side] is ahead. The captures are shown as piece
 * icons and announced as text naming the side, each kind and its count. The advantage is
 * shown as +N and announced as who is ahead in material, never in points.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CapturesLine(captures: Captures, advantage: MaterialAdvantage?, side: Side) {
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
    val lead = advantage?.takeIf { it.side == side }
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FlowRow(
            Modifier
                .weight(1f, fill = false)
                .testTag("captures-${side.name}")
                .clearAndSetSemantics { contentDescription = spoken },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (groups.isEmpty()) spoken else stringResource(R.string.captures_label, name),
                style = MaterialTheme.typography.bodyMedium
            )
            for ((type, _, count) in groups) {
                CapturedKind(Piece(side.opponent, type), count)
            }
        }
        if (lead != null) {
            val advantageSpoken = stringResource(R.string.advantage_spoken, name, lead.amount)
            Text(
                stringResource(R.string.advantage, lead.amount),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .testTag("advantage-${side.name}")
                    .semantics { contentDescription = advantageSpoken }
            )
        }
    }
}

/** One kind of captured piece and how many, on the light squares' colour. */
@Composable
private fun CapturedKind(piece: Piece, count: Int) {
    val colors = CuteTheme.colors
    val glyphSize = MaterialTheme.typography.titleLarge.fontSize
    Row(
        Modifier
            .background(colors.boardLight, MaterialTheme.shapes.small)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PieceGlyph(piece, glyphSize)
        if (count > 1) {
            Text(
                stringResource(R.string.captures_count, count),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink
            )
        }
    }
}

/** The kinds a side can capture, in the order they are shown and announced. */
internal val capturedKinds = listOf(
    PieceType.Pawn to R.plurals.captured_pawns,
    PieceType.Knight to R.plurals.captured_knights,
    PieceType.Bishop to R.plurals.captured_bishops,
    PieceType.Rook to R.plurals.captured_rooks,
    PieceType.Queen to R.plurals.captured_queens
)

/** The online board's promotion choice: queen, rook, bishop or knight, or cancel. */
@Composable
internal fun PromotionDialog(onChosen: (PieceType) -> Unit, onCancelled: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancelled,
        title = { Text(stringResource(R.string.promotion)) },
        text = {
            // Scrolls so that every choice stays reachable at large font scales in landscape.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((type, label) in promotionChoices) {
                    TextButton(
                        onClick = { onChosen(type) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(label)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancelled) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private val promotionChoices = listOf(
    PieceType.Queen to R.string.queen,
    PieceType.Rook to R.string.rook,
    PieceType.Bishop to R.string.bishop,
    PieceType.Knight to R.string.knight
)

/** The sentence [statusSentence] gives for [status], in words. */
@Composable
private fun statusText(status: BoardStatus): String {
    val sentence = statusSentence(status)
    val words = listOfNotNull(
        sentence.side?.let { sideName(it) },
        sentence.reason?.let { stringResource(it) },
        sentence.points?.let { points(it) }
    )
    return stringResource(sentence.text, *words.toTypedArray())
}

/**
 * A piece drawn from the Unicode chess symbols at [fontSize]. White pieces are the filled shape
 * in the white fill under the outlined shape in ink; black pieces are the filled shape in ink,
 * so draw them on the board's light squares' colour. The glyph is hidden from accessibility
 * services: what contains it describes the piece.
 */
@Composable
private fun PieceGlyph(piece: Piece, fontSize: TextUnit, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    val style =
        TextStyle(
            fontSize = fontSize,
            lineHeight = TextUnit.Unspecified,
            textAlign = TextAlign.Center
        )
    // The two shapes of a white piece are drawn one over the other.
    Box(modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (piece.side == Side.White) {
            Text(piece.filled, style = style, color = colors.white)
            Text(piece.outline, style = style, color = colors.ink)
        } else {
            Text(piece.filled, style = style, color = colors.ink)
        }
    }
}

/** U+FE0E asks for the text form, so that no symbol is drawn as an emoji. */
private const val TEXT_PRESENTATION = "\uFE0E"

private val Piece.filled: String
    get() = when (type) {
        PieceType.King -> "♚"
        PieceType.Queen -> "♛"
        PieceType.Rook -> "♜"
        PieceType.Bishop -> "♝"
        PieceType.Knight -> "♞"
        PieceType.Pawn -> "♟"
    } + TEXT_PRESENTATION

private val Piece.outline: String
    get() = when (type) {
        PieceType.King -> "♔"
        PieceType.Queen -> "♕"
        PieceType.Rook -> "♖"
        PieceType.Bishop -> "♗"
        PieceType.Knight -> "♘"
        PieceType.Pawn -> "♙"
    } + TEXT_PRESENTATION
