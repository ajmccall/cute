package md.alasdair.cute.localgame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.localgame.data.MaterialAdvantage
import md.alasdair.cute.ui.components.AnswerButton
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.PrimaryButton
import md.alasdair.cute.ui.components.SecondaryButton
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.theme.CuteTheme

/** The Pass-and-play board destination. [onHome] goes Home, as Back does. */
@Composable
fun BoardRoute(viewModel: LocalGameViewModel = hiltViewModel(), onHome: () -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BoardScreen(
        state = state,
        actions = BoardActions(
            onSquareTapped = viewModel::onSquareTapped,
            onPromotionChosen = viewModel::onPromotionChosen,
            onPromotionCancelled = viewModel::onPromotionCancelled,
            onNewMatch = viewModel::onNewMatchRequested,
            onNextGame = viewModel::onNextGameRequested,
            onResign = viewModel::onResignRequested,
            onAgreeDraw = viewModel::onDrawRequested,
            onOfferDouble = viewModel::onOfferDoubleRequested,
            onTake = viewModel::onDoubleTaken,
            onDecline = viewModel::onDoubleDeclined,
            onConfirm = viewModel::onConfirmed,
            onCancel = viewModel::onCancelled,
            onRetry = viewModel::onRetry,
            onAutomaticDoublesChanged = viewModel::onAutomaticDoublesChanged,
            onAutomaticAnswer = viewModel::onAutomaticAnswer,
            onHome = onHome
        )
    )
}

class BoardActions(
    val onSquareTapped: (Square) -> Unit = {},
    val onPromotionChosen: (PieceType) -> Unit = {},
    val onPromotionCancelled: () -> Unit = {},
    val onNewMatch: () -> Unit = {},
    val onNextGame: () -> Unit = {},
    val onResign: () -> Unit = {},
    val onAgreeDraw: () -> Unit = {},
    val onOfferDouble: () -> Unit = {},
    val onTake: () -> Unit = {},
    val onDecline: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onAutomaticDoublesChanged: (Boolean) -> Unit = {},
    val onAutomaticAnswer: (Boolean) -> Unit = {},
    val onHome: () -> Unit = {}
)

/**
 * The Pass-and-play game screen (design: GameScreen; local-game, The game screen): the band
 * above the board, the top strip, the board in its frame, the bottom strip and the band below,
 * each band as tall as the tallest thing it ever holds, so the board keeps its place in every
 * state. Confirmations open over the board and promotion on it; More opens as a sheet. With no
 * game to show, a saved game that couldn't be read is reported on its own.
 */
@Composable
fun BoardScreen(state: LocalGameUiState, actions: BoardActions, modifier: Modifier = Modifier) {
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val game = state.game
    val screen = GameScreen.of(state)
    BackHandler(enabled = state.promotion != null) { actions.onPromotionCancelled() }
    BackHandler(enabled = state.confirmation != null) { actions.onCancel() }
    Box(modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
        when {
            game != null && screen != null ->
                GameLayout(state, game, screen, actions, onMore = { moreOpen = true })
            state.loading -> Unit
            else -> ReadFailure(state, actions)
        }
        // More waits while a decision, a promotion or a failed save is in hand (C31).
        val moreShown = moreOpen &&
            (screen?.below is BandBelow.Actions || screen?.below == BandBelow.NextSteps)
        if (moreShown) {
            BackHandler { moreOpen = false }
            MoreSheet(
                automaticDoubles = state.automaticDoubles,
                switchEnabled = state.saveStatus.enablesSwitch,
                onAutomaticDoublesChanged = actions.onAutomaticDoublesChanged,
                onNewMatch = {
                    moreOpen = false
                    actions.onNewMatch()
                },
                onDone = { moreOpen = false }
            )
        }
    }
}

@Composable
private fun GameLayout(
    state: LocalGameUiState,
    game: GameRecord,
    screen: GameScreen,
    actions: BoardActions,
    onMore: () -> Unit
) {
    val bottom = state.bottomSide
    val cubeLabel = screen.cube?.let { cubeLabel(it) }
    val above = bandAboveText(screen, game)
    val prompt = promptText(screen, above)
    val focus = remember { FocusRequester() }
    // A new prompt is announced as it arrives, and focus moves to its headline (C36).
    val promptKey = screen.above.takeIf { prompt != null }
    LaunchedEffect(promptKey) { if (promptKey != null) focus.requestFocus() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight
        var frameTop by remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            GameColumn(viewport) {
                BandAbove(
                    above,
                    spoken = prompt ?: above.spoken,
                    ledger = ledgerText(game.matchScore),
                    focus = focus
                )
                PlayerStrip(
                    side = bottom.opponent,
                    game = game,
                    screen = screen,
                    cubeLabel = cubeLabel,
                    modifier = Modifier.padding(bottom = CuteTheme.spacing.space1)
                )
                BoardFrame(Modifier.onPlaced { frameTop = it.positionInParent().y.roundToInt() }) {
                    ChessBoard(
                        position = game.position,
                        bottomSide = bottom,
                        selection = state.selection,
                        destinations = state.destinations,
                        enabled = game.canPlay &&
                            state.saveStatus.enablesGameActions &&
                            state.confirmation == null,
                        onSquareTapped = actions.onSquareTapped,
                        modifier = Modifier.fillMaxSize(),
                        check = screen.check,
                        locked = screen.locked || state.confirmation != null,
                        summary = boardSummary(bottom, above.summaryHeadline, game.position)
                    )
                    val cube = screen.cube
                    if (cube?.place == CubePlace.Centre) {
                        Cube(
                            cube.stake,
                            cube.state,
                            CuteTheme.sizes.cubeCentre,
                            Modifier
                                .align(Alignment.Center)
                                .testTag("cube")
                                .semantics { contentDescription = cubeLabel.orEmpty() }
                        )
                    }
                    state.promotion?.let { move ->
                        PromotionPicker(move.to, game.position.sideToMove, bottom, actions)
                    }
                }
                PlayerStrip(
                    side = bottom,
                    game = game,
                    screen = screen,
                    cubeLabel = cubeLabel,
                    modifier = Modifier.padding(top = CuteTheme.spacing.space1)
                )
                BandBelow(screen.below, state, actions, onMore)
            }
            state.confirmation?.let { confirmation ->
                ConfirmPanel(
                    confirmation,
                    game,
                    actions,
                    Modifier
                        .offset { IntOffset(0, frameTop + 104.dp.roundToPx()) }
                        .padding(horizontal = CuteTheme.spacing.space6)
                )
            }
        }
    }
}

/**
 * The game screen's five parts, top to bottom: the band above takes whatever height the
 * [viewport] leaves, so on a tall screen the extra goes above and the rest sit lower; when
 * nothing is left the screen scrolls (design: Layout specification, other heights).
 */
@Composable
private fun GameColumn(viewport: Dp, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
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

/** The band above the board as shown, and as a screen reader reads it. */
private class BandAboveText(
    val eyebrow: String?,
    val signal: Boolean,
    val headline: Spoken,
    val caption: String?,
    val reason: Spoken?
) {
    /** Eyebrow, headline and caption or reason, as one phrase. */
    val spoken: String get() = listOfNotNull(
        eyebrow,
        headline.spoken.removeSuffix("."),
        caption,
        reason?.spoken?.removeSuffix(".")
    ).joinToString(". ", postfix = ".")

    /** The headline as the board's summary names it. */
    val summaryHeadline: String get() = headline.spoken.removeSuffix(".")
}

/** The ledger as shown, and read as one phrase with units. */
private class LedgerText(
    val white: Spoken,
    val black: Spoken,
    val shown: String,
    val spoken: String
)

/**
 * What's happening (design: GameScreen, above): an eyebrow, the headline in `status` with a
 * caption or reason line, then the one-line ledger, bottom-aligned 8 above the top strip, as
 * tall as the tallest state it holds. Screen readers read the band as one heading, announced as
 * it changes, then the ledger.
 */
@Composable
private fun BandAbove(
    text: BandAboveText,
    spoken: String,
    ledger: LedgerText,
    focus: FocusRequester
) {
    TallestOf(templates = bandAboveTemplates(ledger)) {
        BandAboveContent(
            text,
            ledger,
            Modifier
                .focusRequester(focus)
                .focusable()
                .testTag("status")
                .clearAndSetSemantics {
                    this.text = AnnotatedString(text.headline.shown)
                    contentDescription = spoken
                    heading()
                    liveRegion = LiveRegionMode.Polite
                }
        )
    }
}

@Composable
private fun BandAboveContent(text: BandAboveText, ledger: LedgerText, statusModifier: Modifier) {
    val colors = CuteTheme.colors
    Column(
        Modifier.fillMaxSize().padding(
            start = CuteTheme.spacing.space3,
            end = CuteTheme.spacing.space3,
            bottom = CuteTheme.spacing.space2
        ),
        verticalArrangement = Arrangement.Bottom
    ) {
        Column(statusModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            text.eyebrow?.let { eyebrow ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
                ) {
                    if (text.signal) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .background(colors.signal)
                                .border(CuteTheme.borders.rule, colors.ink)
                        )
                    }
                    CapsLabel(eyebrow)
                }
            }
            Column {
                Text(text.headline.shown, style = CuteTheme.type.status, color = colors.ink)
                text.caption?.let {
                    CapsLabel(it, Modifier.padding(top = 4.dp), color = colors.inkMuted)
                }
                text.reason?.let {
                    Text(
                        it.shown,
                        Modifier.padding(top = 4.dp),
                        style = CuteTheme.type.bodySm,
                        color = colors.inkSoft
                    )
                }
            }
        }
        Ledger(ledger, Modifier.padding(top = CuteTheme.spacing.space2))
    }
}

/**
 * The tallest things the band above ever holds, at this width and text size: a double at 64,
 * an automatic double's line, and a result with the longest reason line.
 */
@Composable
private fun bandAboveTemplates(ledger: LedgerText): List<@Composable () -> Unit> {
    val black = sideName(Side.Black)
    val white = sideName(Side.White)
    val total = bareTotal(29).shown
    val oneStopped = stringResource(R.string.ended_one_stopped, black, white)
    val templates = listOf(
        BandAboveText(
            stringResource(R.string.response, black),
            signal = true,
            headline = plain(stringResource(R.string.doubled, black, DoublingCube.MAX_STAKE)),
            caption = null,
            reason = null
        ),
        BandAboveText(
            stringResource(R.string.automatic_choose, black),
            signal = true,
            headline = plain(stringResource(R.string.automatic_title)),
            caption = null,
            reason = plain(stringResource(R.string.automatic_only_one, points(32)))
        ),
        BandAboveText(
            stringResource(R.string.game_over),
            signal = false,
            headline = plain(stringResource(R.string.win_points, black, points(32))),
            caption = null,
            reason = plain("$oneStopped ${stringResource(R.string.reaches, black, total)}")
        ),
        BandAboveText(
            stringResource(R.string.game_over),
            signal = false,
            headline = plain(stringResource(R.string.match_winner, black)),
            caption = null,
            reason = plain("$oneStopped ${stringResource(R.string.reaches_match, black, total)}")
        )
    )
    return templates.map { text -> { BandAboveContent(text, ledger, Modifier) } }
}

private fun plain(text: String) = Spoken(text, text)

/** The ledger (design: Ledger): MATCH TO 15 · WHITE 9 · BLACK 11, read as one phrase. */
@Composable
private fun Ledger(ledger: LedgerText, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    val strong = CuteTheme.borders.ruleStrong
    val hairline = CuteTheme.borders.hairline
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 32.dp)
            .drawBehind {
                drawRect(colors.ink, size = Size(size.width, strong.toPx()))
                drawRect(
                    colors.ink,
                    topLeft = Offset(0f, size.height - hairline.toPx()),
                    size = Size(size.width, hairline.toPx())
                )
            }
            .testTag("matchScore")
            .clearAndSetSemantics {
                text = AnnotatedString(ledger.shown)
                contentDescription = ledger.spoken
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        val cells = listOf(
            stringResource(R.string.ledger_target) to MatchScore.TARGET.toString(),
            sideName(Side.White) to ledger.white.shown,
            sideName(Side.Black) to ledger.black.shown
        )
        cells.forEachIndexed { index, (caption, value) ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(vertical = 6.dp)
                        .width(hairline)
                        .fillMaxHeight()
                        .background(colors.ink)
                )
            }
            Row(
                Modifier
                    .weight(1f)
                    .padding(start = if (index == 0) 0.dp else 8.dp, end = 4.dp, top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CapsLabel(caption, style = CuteTheme.type.labelSm, color = colors.inkMuted)
                Text(value, style = CuteTheme.type.number, color = colors.ink)
            }
        }
    }
}

/**
 * A player strip (design: PlayerStrip): the colour, its name, its captures and material lead,
 * the To move tag on the side to move's strip, and the cube's place, whose last 40 belong to the
 * cube, empty or not.
 */
@Composable
private fun PlayerStrip(
    side: Side,
    game: GameRecord,
    screen: GameScreen,
    cubeLabel: String?,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = CuteTheme.sizes.stripH)
            .padding(horizontal = CuteTheme.spacing.space3)
            .testTag("strip-${side.name}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
    ) {
        Box(
            Modifier
                .size(10.dp)
                .background(if (side == Side.White) colors.white else colors.ink)
                .border(CuteTheme.borders.ruleStrong, colors.ink)
        )
        CapsLabel(sideName(side))
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CapturedPieces(game.captures, side, Modifier.weight(1f, fill = false))
            game.materialAdvantage?.takeIf { it.side == side }?.let { Advantage(it) }
        }
        if (screen.toMove == side) {
            CapsLabel(
                stringResource(R.string.to_move),
                Modifier.background(colors.ink).padding(horizontal = 7.dp, vertical = 3.dp),
                color = colors.onInk
            )
        }
        Box(Modifier.size(CuteTheme.sizes.cubeStrip), contentAlignment = Alignment.Center) {
            val cube = screen.cube
            if (cube != null && cube.place.strip == side) {
                Cube(
                    cube.stake,
                    cube.state,
                    CuteTheme.sizes.cubeStrip,
                    Modifier.testTag("cube").semantics {
                        contentDescription = cubeLabel.orEmpty()
                    }
                )
            }
        }
    }
}

/**
 * The opponent's pieces [side] has captured (design: Captures), as piece icons grouped by kind,
 * pawn to queen, the same kind overlapping, with no count; announced as text with counts.
 */
@Composable
private fun CapturedPieces(captures: Captures, side: Side, modifier: Modifier = Modifier) {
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
    // With none, a sliver keeps the announcement's place in the strip without drawing anything.
    val width = offsets.lastOrNull()?.plus(size) ?: 1.dp
    val kinds = groups.flatMap { (type, _, count) -> List(count) { type } }
    Box(
        modifier
            .width(width)
            .height(size)
            .testTag("captures-${side.name}")
            .clearAndSetSemantics { contentDescription = spoken }
    ) {
        kinds.forEachIndexed { index, type ->
            PieceImage(Piece(side.opponent, type), Modifier.offset(x = offsets[index]).size(size))
        }
    }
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
private fun BoardFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = CuteTheme.colors
    val edge = CuteTheme.sizes.frameEdge
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(colors.ink)
            .drawBehind {
                val mark = Size(edge.toPx(), 2.dp.toPx())
                val y = size.height / 2 - mark.height / 2
                drawRect(colors.frameHinge, Offset(0f, y), mark)
                drawRect(colors.frameHinge, Offset(size.width - mark.width, y), mark)
            }
            .padding(edge),
        content = content
    )
}

/**
 * The promotion choice on the board (design: Board, promotion): a white picker over the
 * promotion file, four squares tall from the promotion [square], queen to knight in the
 * mover's colour, each at least the 48 dp touch target.
 */
@Composable
private fun PromotionPicker(square: Square, side: Side, bottom: Side, actions: BoardActions) {
    val colors = CuteTheme.colors
    BoxWithConstraints(Modifier.fillMaxSize().padding(CuteTheme.borders.ruleStrong)) {
        val squareSize = maxWidth / 8
        val column = if (bottom == Side.White) square.file else 7 - square.file
        val fromTop = (bottom == Side.White) == (square.rank == 7)
        val choice = maxOf(squareSize, CuteTheme.sizes.tapMin)
        val pickerHeight = choice * 4 + 8.dp
        val x = (squareSize * column + (squareSize - choice) / 2 - 4.dp)
            .coerceIn(0.dp, maxWidth - choice - 8.dp)
        val y = if (fromTop) 0.dp else maxHeight - pickerHeight
        Column(
            Modifier
                .offset(x = x, y = y)
                .width(choice + 8.dp)
                .background(colors.white)
                .border(CuteTheme.borders.ruleStrong, colors.ink)
                .padding(4.dp)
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
                                    Offset(0f, size.height - 1.dp.toPx()),
                                    Size(size.width, 1.dp.toPx())
                                )
                            }
                        }
                        .clickable(role = Role.Button) { actions.onPromotionChosen(type) }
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

/**
 * What you can do (design: GameScreen, below): one row, the game actions 8 under the bottom
 * strip, or what replaces them bottom-aligned, as tall as the tallest thing it ever holds.
 */
@Composable
private fun BandBelow(
    below: BandBelow,
    state: LocalGameUiState,
    actions: BoardActions,
    onMore: () -> Unit
) {
    val templates: List<@Composable () -> Unit> = listOf(
        BandBelow.Actions(canOfferDouble = true),
        BandBelow.DoubleAnswers(Side.Black, stake = 32, declineEndsMatch = true),
        BandBelow.AutomaticAnswers(stake = 32),
        BandBelow.NextSteps,
        BandBelow.MatchOverSteps,
        BandBelow.Retry
    ).map { template ->
        { BandBelowContent(template, BoardActions(), onMore = {}) }
    }
    TallestOf(templates) {
        BandBelowContent(
            below,
            actions = actions,
            onMore = onMore,
            enabled = state.saveStatus.enablesGameActions,
            actionsEnabled = state.saveStatus.enablesGameActions && state.confirmation == null
        )
    }
}

@Composable
private fun BandBelowContent(
    below: BandBelow,
    actions: BoardActions,
    onMore: () -> Unit,
    enabled: Boolean = true,
    actionsEnabled: Boolean = enabled
) {
    val row = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    val cell = Modifier.fillMaxHeight()
    Box(
        Modifier.fillMaxSize().padding(
            start = CuteTheme.spacing.space3,
            end = CuteTheme.spacing.space3,
            top = CuteTheme.spacing.space2,
            bottom = CuteTheme.spacing.space2
        ),
        contentAlignment = if (below is BandBelow.Actions) {
            Alignment.TopStart
        } else {
            Alignment.BottomStart
        }
    ) {
        when (below) {
            is BandBelow.Actions -> Row(row, horizontalArrangement = gap) {
                SecondaryButton(
                    stringResource(R.string.agree_draw),
                    actions.onAgreeDraw,
                    cell.weight(1f),
                    actionsEnabled
                )
                SecondaryButton(
                    stringResource(R.string.resign),
                    actions.onResign,
                    cell.weight(1f),
                    actionsEnabled
                )
                // Today's doubling control, until the cube is the control (#185).
                SecondaryButton(
                    stringResource(R.string.offer_double),
                    actions.onOfferDouble,
                    cell.weight(1f),
                    actionsEnabled && below.canOfferDouble
                )
                SecondaryButton(stringResource(R.string.more), onMore, cell.weight(1f))
            }
            is BandBelow.DoubleAnswers -> Row(row, horizontalArrangement = gap) {
                AnswerButton(
                    stringResource(R.string.take),
                    stringResource(R.string.play_for, points(below.stake * 2)),
                    actions.onTake,
                    cell.weight(1f),
                    enabled
                )
                AnswerButton(
                    stringResource(R.string.decline),
                    declineConsequence(below),
                    actions.onDecline,
                    cell.weight(1f),
                    enabled
                )
            }
            is BandBelow.AutomaticAnswers -> Row(row, horizontalArrangement = gap) {
                AnswerButton(
                    stringResource(R.string.automatic_continue),
                    stringResource(R.string.automatic_continue_effect, points(below.stake * 2)),
                    { actions.onAutomaticAnswer(true) },
                    cell.weight(1f),
                    enabled
                )
                AnswerButton(
                    stringResource(R.string.automatic_stop),
                    stringResource(R.string.automatic_stop_effect, pointsTotal(below.stake).shown),
                    { actions.onAutomaticAnswer(false) },
                    cell.weight(1f),
                    enabled
                )
            }
            is BandBelow.CancelPromotion -> SecondaryButton(
                stringResource(R.string.promotion_cancel, below.square.name),
                actions.onPromotionCancelled,
                Modifier.fillMaxWidth()
            )
            BandBelow.Retry -> PrimaryButton(
                stringResource(R.string.retry),
                actions.onRetry,
                Modifier.fillMaxWidth()
            )
            BandBelow.NextSteps -> Row(row, horizontalArrangement = gap) {
                PrimaryButton(
                    stringResource(R.string.next_game),
                    actions.onNextGame,
                    cell.weight(1f),
                    actionsEnabled
                )
                SecondaryButton(
                    stringResource(R.string.new_match),
                    actions.onNewMatch,
                    cell.weight(1f),
                    actionsEnabled
                )
                SecondaryButton(stringResource(R.string.more), onMore, cell.weight(1f))
            }
            BandBelow.MatchOverSteps -> Row(row, horizontalArrangement = gap) {
                PrimaryButton(
                    stringResource(R.string.new_match),
                    actions.onNewMatch,
                    cell.weight(1f),
                    actionsEnabled
                )
                SecondaryButton(stringResource(R.string.home), actions.onHome, cell.weight(1f))
            }
        }
    }
}

@Composable
private fun declineConsequence(answers: BandBelow.DoubleAnswers): String = stringResource(
    if (answers.declineEndsMatch) R.string.decline_wins_match else R.string.decline_wins,
    sideName(answers.offerer),
    points(answers.stake)
)

/**
 * A confirmation over the board (design: ConfirmDialog): an eyebrow naming the action, the
 * question, its consequence, the action and Keep playing. Back closes it too.
 */
@Composable
private fun ConfirmPanel(
    confirmation: Confirmation,
    game: GameRecord?,
    actions: BoardActions,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val text = confirmText(confirmation, game)
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.white)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
            .padding(CuteTheme.spacing.space4)
            .testTag("confirmation")
            .semantics { paneTitle = text.question },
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
            PrimaryButton(
                text.action,
                actions.onConfirm,
                Modifier.weight(1f).fillMaxHeight().testTag("confirm-action"),
                minHeight = CuteTheme.sizes.tapMin
            )
            SecondaryButton(
                stringResource(R.string.keep_playing),
                actions.onCancel,
                Modifier.weight(1f).fillMaxHeight().testTag("keep-playing")
            )
        }
    }
}

private class ConfirmText(
    val eyebrow: String,
    val question: String,
    val consequence: String?,
    val action: String
)

@Composable
private fun confirmText(confirmation: Confirmation, game: GameRecord?): ConfirmText {
    val stake = game?.cube?.stake ?: 1
    return when (confirmation) {
        Confirmation.Resign -> {
            val side = game?.position?.sideToMove ?: Side.White
            val endsMatch = game?.resigned()?.matchOver == true
            ConfirmText(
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
        }
        Confirmation.Draw -> ConfirmText(
            stringResource(R.string.agree_draw),
            stringResource(R.string.confirm_draw),
            stringResource(
                R.string.confirm_draw_consequence,
                pointsTotal(stake).shown,
                points(stake)
            ),
            stringResource(R.string.agree_draw)
        )
        Confirmation.Replace -> ConfirmText(
            stringResource(R.string.new_match),
            stringResource(R.string.confirm_replace),
            game?.matchScore?.let {
                stringResource(
                    R.string.confirm_replace_consequence,
                    bareTotal(it.whiteHalves).shown,
                    bareTotal(it.blackHalves).shown
                )
            },
            stringResource(R.string.start_new_match)
        )
    }
}

/**
 * The saved game couldn't be read (local-game#C5): the failure named, with no board, then Retry
 * and New match, which asks first (design: Screens outside a game, 11.1).
 */
@Composable
private fun ReadFailure(state: LocalGameUiState, actions: BoardActions) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = CuteTheme.spacing.space3)
            .padding(top = CuteTheme.spacing.space8, bottom = CuteTheme.spacing.space2),
        verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)
    ) {
        Text(
            stringResource(R.string.read_failure),
            Modifier.testTag("status").semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = CuteTheme.type.status,
            color = CuteTheme.colors.ink
        )
        state.confirmation?.let { ConfirmPanel(it, null, actions) }
        Spacer(Modifier.weight(1f))
        PrimaryButton(
            stringResource(R.string.retry),
            actions.onRetry,
            Modifier.fillMaxWidth(),
            enabled = state.confirmation == null
        )
        SecondaryButton(
            stringResource(R.string.new_match),
            actions.onNewMatch,
            Modifier.fillMaxWidth(),
            enabled = state.confirmation == null,
            minHeight = CuteTheme.sizes.buttonH
        )
    }
}

/** The band above for [screen], as shown and as read. */
@Composable
private fun bandAboveText(screen: GameScreen, game: GameRecord): BandAboveText {
    val above = screen.above
    val eyebrow = when (val e = above.eyebrow) {
        is Eyebrow.ToAnswer -> stringResource(R.string.response, sideName(e.responder))
        is Eyebrow.ChoosePrivately ->
            stringResource(R.string.automatic_choose, sideName(e.responder))
        Eyebrow.GameOver -> stringResource(R.string.game_over)
        null -> null
    }
    val line = above.line
    return BandAboveText(
        eyebrow = eyebrow,
        signal = above.eyebrow is Eyebrow.ToAnswer || above.eyebrow is Eyebrow.ChoosePrivately,
        headline = headlineText(above.headline),
        caption = if (line == BandLine.Check) stringResource(R.string.check) else null,
        reason = when (line) {
            is BandLine.OnlyOneWins ->
                plain(stringResource(R.string.automatic_only_one, points(line.stake)))
            is BandLine.Reason -> reasonText(line, game)
            else -> null
        }
    )
}

@Composable
private fun headlineText(headline: Headline): Spoken = when (headline) {
    is Headline.ToMove -> plain(stringResource(R.string.turn, sideName(headline.side)))
    is Headline.Doubles ->
        plain(stringResource(R.string.doubled, sideName(headline.offerer), headline.stake))
    Headline.AutomaticDouble -> plain(stringResource(R.string.automatic_title))
    is Headline.Wins -> plain(
        if (headline.stake == null) {
            stringResource(R.string.win_plain, sideName(headline.winner))
        } else {
            stringResource(R.string.win_points, sideName(headline.winner), points(headline.stake))
        }
    )
    is Headline.Draw -> if (headline.stake == null) {
        plain(stringResource(R.string.draw_plain))
    } else {
        val each = pointsTotal(headline.stake)
        Spoken(
            stringResource(R.string.draw_each, each.shown),
            stringResource(R.string.draw_each, each.spoken)
        )
    }
    is Headline.WinsMatch ->
        plain(stringResource(R.string.match_winner, sideName(headline.winner)))
    is Headline.MatchDrawn -> {
        val white = bareTotal(headline.score.whiteHalves)
        val black = bareTotal(headline.score.blackHalves)
        Spoken(
            stringResource(R.string.match_draw, white.shown, black.shown),
            stringResource(R.string.match_draw, white.spoken, black.spoken)
        )
    }
    Headline.PromotePawn -> plain(stringResource(R.string.promotion))
    Headline.ChangeNotSaved -> plain(stringResource(R.string.write_failure))
}

@Composable
private fun reasonText(line: BandLine.Reason, game: GameRecord): Spoken {
    val winner = line.winner
    val loser = winner?.opponent ?: game.position.sideToMove
    val ended = when (line.reason) {
        EndReason.Checkmate -> stringResource(R.string.ended_checkmate)
        EndReason.Stalemate -> stringResource(R.string.ended_stalemate)
        EndReason.InsufficientMaterial -> stringResource(R.string.ended_insufficient_material)
        EndReason.Resignation -> stringResource(R.string.ended_resigned, sideName(loser))
        EndReason.DoubleDeclined -> stringResource(R.string.ended_declined, sideName(loser))
        EndReason.Agreement -> stringResource(R.string.ended_agreed)
        EndReason.OpponentStopped ->
            stringResource(R.string.ended_one_stopped, sideName(loser.opponent), sideName(loser))
        EndReason.BothStopped -> stringResource(R.string.ended_both_stopped)
    }
    val reaches = line.reaches ?: return plain(ended)
    val total = bareTotal(reaches.halves)
    val res = if (reaches.match) R.string.reaches_match else R.string.reaches
    val name = sideName(reaches.side)
    return Spoken(
        "$ended ${stringResource(res, name, total.shown)}",
        "$ended ${stringResource(res, name, total.spoken)}"
    )
}

/**
 * The prompt a doubling decision announces once as it arrives (`prompt`): the band above, then
 * each answer with its consequence; null while no decision waits.
 */
@Composable
private fun promptText(screen: GameScreen, above: BandAboveText): String? {
    val band = above.spoken.removeSuffix(".")
    return when (val below = screen.below) {
        is BandBelow.DoubleAnswers -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.take),
            lowerFirst(stringResource(R.string.play_for, points(below.stake * 2))),
            stringResource(R.string.decline),
            declineConsequence(below)
        )
        is BandBelow.AutomaticAnswers -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.automatic_continue),
            lowerFirst(
                stringResource(R.string.automatic_continue_effect, points(below.stake * 2))
            ),
            stringResource(R.string.automatic_stop),
            lowerFirst(
                stringResource(R.string.automatic_stop_effect, pointsTotal(below.stake).spoken)
            )
        )
        else -> null
    }
}

/** A consequence inside the prompt's sentence: “Take: play for 8 points.” */
private fun lowerFirst(text: String) = text.replaceFirstChar { it.lowercaseChar() }

@Composable
private fun ledgerText(score: MatchScore): LedgerText {
    val white = bareTotal(score.whiteHalves)
    val black = bareTotal(score.blackHalves)
    return LedgerText(
        white,
        black,
        stringResource(R.string.ledger, MatchScore.TARGET, white.shown, black.shown),
        stringResource(
            R.string.ledger_spoken,
            points(MatchScore.TARGET),
            pointsTotal(score.whiteHalves).spoken,
            pointsTotal(score.blackHalves).spoken
        )
    )
}

/** The cube's label by its place (`cube`, `cubeFree`, `cubeOffered`, `cubeFinal`). */
@Composable
private fun cubeLabel(cube: CubeView): String {
    val automatic = cube.state == CubeState.Automatic
    return when (val place = cube.place) {
        is CubePlace.Free -> stringResource(
            if (automatic) R.string.cube_free_automatic else R.string.cube_free,
            cube.stake
        )
        is CubePlace.Owned -> stringResource(
            if (automatic) R.string.cube_owned_automatic else R.string.cube_owned,
            cube.stake,
            sideName(place.side)
        )
        CubePlace.Centre -> stringResource(R.string.cube_offered, cube.stake)
        is CubePlace.Final -> place.winner?.let {
            stringResource(R.string.cube_final, cube.stake, sideName(it))
        } ?: stringResource(R.string.cube_final_draw, cube.stake, pointsTotal(cube.stake).spoken)
    }
}

/** The board's summary (`boardSummary`): who is at the bottom, the headline and the pieces. */
@Composable
private fun boardSummary(bottom: Side, headline: String, position: Position): String {
    val listed = boardPieces(position)
    val named = listed.pieces.map { (piece, square) ->
        stringResource(R.string.piece_on, stringResource(piece.nameRes), square.name)
    }
    val separator = stringResource(R.string.pieces_separator)
    val pieces = when {
        listed is BoardPieces.All -> named.joinToString(separator)
        named.isEmpty() -> stringResource(R.string.every_piece)
        else -> (named + stringResource(R.string.every_other_piece)).joinToString(separator)
    }
    return stringResource(R.string.board_summary, sideName(bottom), headline, pieces)
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun BoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(saveStatus = SaveStatus.Idle, game = GameRecord.New),
            actions = BoardActions()
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun FinishedBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(
                saveStatus = SaveStatus.Idle,
                game = GameRecord(Position.Opening, null, DoublingCube(2))
                    .copy(matchScore = MatchScore(18, 22))
                    .ended(GameResult(Side.Black, EndReason.Checkmate))
            ),
            actions = BoardActions()
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun DoubleResponseBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(
                saveStatus = SaveStatus.Idle,
                game = GameRecord(
                    Position.Opening,
                    result = null,
                    cube = DoublingCube(stake = 4, nextDoubler = Side.White, pending = true),
                    captures = Captures(
                        white = listOf(PieceType.Pawn, PieceType.Knight, PieceType.Pawn),
                        black = listOf(PieceType.Bishop)
                    ),
                    matchScore = MatchScore(18, 22)
                )
            ),
            actions = BoardActions()
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun ConfirmBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(
                saveStatus = SaveStatus.Idle,
                game = GameRecord.New,
                confirmation = Confirmation.Replace
            ),
            actions = BoardActions()
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun UnreadableBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(saveStatus = SaveStatus.Idle),
            actions = BoardActions()
        )
    }
}
