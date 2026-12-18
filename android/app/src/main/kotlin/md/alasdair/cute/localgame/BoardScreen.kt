package md.alasdair.cute.localgame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.components.TapSafeguarded
import md.alasdair.cute.ui.components.focusInPlace
import md.alasdair.cute.ui.components.tapGuarded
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
    TapSafeguarded { guard -> BoardScreenContent(state, actions, modifier.then(guard)) }
}

@Composable
private fun BoardScreenContent(
    state: LocalGameUiState,
    actions: BoardActions,
    modifier: Modifier = Modifier
) {
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var moreClosed by remember { mutableIntStateOf(0) }
    val moreFocus = remember { FocusRequester() }
    val game = state.game
    val screen = GameScreen.of(state)
    BackHandler(enabled = state.promotion != null) { actions.onPromotionCancelled() }
    BackHandler(enabled = state.confirmation != null) { actions.onCancel() }
    // Closing More with Done or Back returns focus to More (C33).
    LaunchedEffect(moreClosed) { if (moreClosed > 0) moreFocus.requestFocus() }
    Box(modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
        when {
            game != null && screen != null ->
                GameLayout(state, game, screen, actions, onMore = { moreOpen = true }, moreFocus)
            state.loading -> Unit
            else -> ReadFailure(state, actions)
        }
        // More waits while a decision, a promotion or a failed save is in hand (C31).
        val moreShown = moreOpen &&
            (screen?.below is BandBelow.Actions || screen?.below == BandBelow.NextSteps)
        if (moreShown) {
            PassAndPlayMoreSheet(
                automaticDoubles = state.automaticDoubles,
                switchEnabled = state.saveStatus.enablesSwitch,
                onAutomaticDoublesChanged = actions.onAutomaticDoublesChanged,
                onNewMatch = {
                    moreOpen = false
                    actions.onNewMatch()
                },
                onDone = {
                    moreOpen = false
                    moreClosed++
                }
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
    onMore: () -> Unit,
    moreFocus: FocusRequester
) {
    val bottom = state.bottomSide
    val cubeLabel = screen.cube?.let { cubeLabel(it) }
    val above = bandAboveText(screen, game)
    val prompt = promptText(screen, above)
    val focus = remember { FocusRequester() }
    // A new prompt is announced as it arrives, and focus moves to its headline (C36).
    val promptKey = screen.above.takeIf { prompt != null }
    LaunchedEffect(promptKey) { if (promptKey != null) focus.requestFocus() }
    val targets = remember { CubeTargets() }
    var cubeDragging by remember { mutableStateOf(false) }
    val cube = screen.cube
    val controls = cube?.let { cubeControls(it, state, targets, actions) }
    val hint = cube?.let { cubeHint(it, game, controls) }
    val cubeOn: (Side?) -> Boolean = { side ->
        cube != null &&
            if (side == null) cube.place == CubePlace.Centre else cube.place.strip == side
    }
    val travel = rememberCubeTravel(cube)
    val cubeControl: @Composable (Dp) -> Unit = { size ->
        if (cube != null) {
            CubeControl(
                cube,
                size,
                cubeLabel.orEmpty(),
                hint,
                controls,
                Modifier.testTag("cube"),
                hidden = travel.hiding(cube.place),
                onDragging = { cubeDragging = it },
                onDrawnAt = { travel.drawn(cube.place, it) },
                onLetGo = travel::letGo
            )
        }
    }
    val ledger = ledgerText(game.matchScore)
    val heading = Modifier
        .focusRequester(focus)
        .focusInPlace()
        .testTag("status")
        .clearAndSetSemantics {
            this.text = AnnotatedString(above.headline.shown)
            contentDescription = prompt ?: above.spoken
            heading()
            liveRegion = LiveRegionMode.Polite
        }
    val strip: @Composable (Side, Boolean, Modifier) -> Unit = { side, twoLines, modifier ->
        PlayerStrip(
            side = side,
            game = game,
            screen = screen,
            cube = cubeControl.takeIf { cubeOn(side) },
            twoLines = twoLines,
            modifier = modifier.zIndex(if (cubeDragging && cubeOn(side)) 1f else 0f)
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
            if (cubeOn(null)) {
                Box(Modifier.align(Alignment.Center)) {
                    cubeControl(CuteTheme.sizes.cubeCentre)
                }
            }
            state.promotion?.let { move ->
                PromotionPicker(move.to, game.position.sideToMove, bottom, actions)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxHeight
        val columns = actionsNeedColumn(
            listOf(R.string.agree_draw, R.string.resign, R.string.more).map { stringResource(it) },
            maxWidth
        )
        StackWhenTight(
            viewport,
            columns,
            bands = listOf(
                { TallestOf(bandAboveTemplates(ledger)) {} },
                { TallestOf(bandBelowTemplates()) {} }
            )
        ) { stacked ->
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                val topStrip = Modifier
                    .padding(bottom = CuteTheme.spacing.space1)
                    .onPlaced { targets.top = it }
                val bottomStrip = Modifier
                    .padding(top = CuteTheme.spacing.space1)
                    .onPlaced { targets.bottom = it }
                if (stacked) {
                    // The band above sits below the actions, and is still read first (C36).
                    Column(
                        Modifier
                            .onPlaced { travel.content = it }
                            .semantics { isTraversalGroup = true }
                    ) {
                        strip(bottom.opponent, columns, topStrip)
                        frame()
                        strip(bottom, columns, bottomStrip)
                        StackedActions(screen.below, columns, state, actions, onMore, moreFocus)
                        BandAboveContent(
                            above,
                            ledger,
                            heading,
                            Modifier.semantics {
                                isTraversalGroup = true
                                traversalIndex = -1f
                            },
                            stacked = true,
                            ledgerRows = columns
                        )
                        StackedAnswers(screen.below, screen.above.eyebrow, columns, state, actions)
                    }
                } else {
                    GameColumn(viewport, Modifier.onPlaced { travel.content = it }) {
                        TallestOf(templates = bandAboveTemplates(ledger)) {
                            BandAboveContent(above, ledger, heading)
                        }
                        strip(bottom.opponent, false, topStrip)
                        frame()
                        strip(bottom, false, bottomStrip)
                        BandBelow(
                            screen.below,
                            screen.above.eyebrow,
                            state,
                            actions,
                            onMore,
                            moreFocus
                        )
                    }
                }
                travel.InTransit()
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
}

/**
 * The game screen's five parts, top to bottom: the band above takes whatever height the
 * [viewport] leaves, so on a tall screen the extra goes above and the rest sit lower; when
 * nothing is left the screen scrolls (design: Layout specification, other heights).
 */
@Composable
private fun GameColumn(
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
 * The band above's content (design: GameScreen, above): an eyebrow, the headline in `status`
 * with a caption or reason line, then the one-line ledger, bottom-aligned 8 above the top strip.
 * The [heading] modifier goes on the eyebrow, headline and line, which screen readers read as
 * one heading, announced as it changes, and not on the ledger, which they read after it.
 * [stacked] below the game actions (C35), it starts at the top, with the ledger in [ledgerRows]
 * at the largest text sizes.
 */
@Composable
private fun BandAboveContent(
    text: BandAboveText,
    ledger: LedgerText,
    heading: Modifier,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
    ledgerRows: Boolean = false
) {
    val colors = CuteTheme.colors
    val spacing = CuteTheme.spacing
    Column(
        if (stacked) {
            modifier.fillMaxWidth().padding(
                start = spacing.space3,
                end = spacing.space3,
                top = spacing.space4
            )
        } else {
            modifier.fillMaxSize().padding(
                start = spacing.space3,
                end = spacing.space3,
                bottom = spacing.space2
            )
        },
        verticalArrangement = if (stacked) Arrangement.Top else Arrangement.Bottom
    ) {
        Column(heading, verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                text.took?.let {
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
        Ledger(ledger, Modifier.padding(top = CuteTheme.spacing.space2), rows = ledgerRows)
    }
}

/**
 * The tallest things the band above ever holds, at this width and text size: a turn in check
 * after a take at 64, a double at 64, an automatic double's line, and a result with the longest
 * reason line.
 */
@Composable
private fun bandAboveTemplates(ledger: LedgerText): List<@Composable () -> Unit> {
    val black = sideName(Side.Black)
    val white = sideName(Side.White)
    val total = bareTotal(29).shown
    val oneStopped = stringResource(R.string.ended_one_stopped, black, white)
    val templates = listOf(
        BandAboveText(
            eyebrow = null,
            signal = false,
            headline = plain(stringResource(R.string.turn, black)),
            caption = stringResource(R.string.check),
            reason = null,
            took = stringResource(R.string.took, white, DoublingCube.MAX_STAKE)
        ),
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

/**
 * The ledger (design: Ledger): MATCH TO 15 · WHITE 9 · BLACK 11, read as one phrase; as [rows],
 * one under another with each value at the end, at the largest text sizes (design: 10.3).
 */
@Composable
private fun Ledger(ledger: LedgerText, modifier: Modifier = Modifier, rows: Boolean = false) {
    val colors = CuteTheme.colors
    val strong = CuteTheme.borders.ruleStrong
    val hairline = CuteTheme.borders.hairline
    val ruled = modifier
        .fillMaxWidth()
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
        }
    val cells = listOf(
        stringResource(R.string.ledger_target) to MatchScore.TARGET.toString(),
        sideName(Side.White) to ledger.white.shown,
        sideName(Side.Black) to ledger.black.shown
    )
    if (rows) {
        Column(ruled.padding(vertical = CuteTheme.spacing.space2)) {
            cells.forEach { (caption, value) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CapsLabel(
                        caption,
                        Modifier.weight(1f),
                        style = CuteTheme.type.labelSm,
                        color = colors.inkMuted
                    )
                    Text(value, style = CuteTheme.type.number, color = colors.ink, softWrap = false)
                }
            }
        }
        return
    }
    Row(ruled.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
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
            // At large text a value goes under its caption rather than breaking.
            FlowRow(
                Modifier
                    .weight(1f)
                    .padding(start = if (index == 0) 0.dp else 8.dp, end = 4.dp, top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                CapsLabel(caption, style = CuteTheme.type.labelSm, color = colors.inkMuted)
                Text(value, style = CuteTheme.type.number, color = colors.ink, softWrap = false)
            }
        }
    }
}

/**
 * A player strip (design: PlayerStrip): the colour, its name, its captures and material lead,
 * the To move tag on the side to move's strip, and the cube's place, whose last 40 belong to the
 * cube, empty or not. In [twoLines], at the largest text sizes, the captures and the tag go on a
 * second line, kept whether or not they're shown, so the first capture or the tag can't move
 * the board or the game actions (design: Largest text sizes).
 */
@Composable
private fun PlayerStrip(
    side: Side,
    game: GameRecord,
    screen: GameScreen,
    cube: (@Composable (Dp) -> Unit)?,
    modifier: Modifier = Modifier,
    twoLines: Boolean = false
) {
    val colors = CuteTheme.colors
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    val swatch: @Composable () -> Unit = {
        Box(
            Modifier
                .size(10.dp)
                .background(if (side == Side.White) colors.white else colors.ink)
                .border(CuteTheme.borders.ruleStrong, colors.ink)
        )
    }
    val captures: @Composable RowScope.() -> Unit = {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CapturedPieces(game.captures, side, Modifier.weight(1f, fill = false))
            game.materialAdvantage?.takeIf { it.side == side }?.let { Advantage(it) }
        }
    }
    val tag: @Composable () -> Unit = {
        if (screen.toMove == side) ToMoveTag()
    }
    val cubePlace: @Composable () -> Unit = {
        Box(Modifier.size(CuteTheme.sizes.cubeStrip), contentAlignment = Alignment.Center) {
            cube?.invoke(CuteTheme.sizes.cubeStrip)
        }
    }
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
                CapsLabel(sideName(side), Modifier.weight(1f))
                cubePlace()
            }
            TallestOf(
                templates = listOf { ToMoveTag() },
                modifier = Modifier.heightIn(min = STRIP_SECOND_LINE)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = gap
                ) {
                    captures()
                    tag()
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
        CapsLabel(sideName(side))
        captures()
        tag()
        cubePlace()
    }
}

/** The strip's second line at the largest text sizes (design: Largest text sizes). */
private val STRIP_SECOND_LINE = 40.dp

/** To move, on the strip of the side to move (design: PlayerStrip, tag). */
@Composable
private fun ToMoveTag() {
    val colors = CuteTheme.colors
    CapsLabel(
        stringResource(R.string.to_move),
        Modifier.background(colors.ink).padding(horizontal = 7.dp, vertical = 3.dp),
        color = colors.onInk
    )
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
                        .tapGuarded()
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
 * What it holds for each [below] and [eyebrow] are new controls, never the last ones reused,
 * so a touch on White's Continue can't act on Black's in its place (local-game#C32).
 */
@Composable
private fun BandBelow(
    below: BandBelow,
    eyebrow: Eyebrow?,
    state: LocalGameUiState,
    actions: BoardActions,
    onMore: () -> Unit,
    moreFocus: FocusRequester
) {
    TallestOf(bandBelowTemplates()) {
        key(below, eyebrow) {
            BandBelowContent(
                below,
                actions = actions,
                onMore = onMore,
                moreFocus = moreFocus,
                enabled = state.saveStatus.enablesGameActions,
                actionsEnabled = state.saveStatus.enablesGameActions && state.confirmation == null
            )
        }
    }
}

/** The tallest things the band below ever holds, at this width and text size. */
private fun bandBelowTemplates(): List<@Composable () -> Unit> = listOf(
    BandBelow.Actions,
    BandBelow.DoubleAnswers(Side.Black, stake = 32, declineEndsMatch = true),
    BandBelow.AutomaticAnswers(stake = 32),
    BandBelow.NextSteps,
    BandBelow.MatchOverSteps,
    BandBelow.Retry
).map { template ->
    { BandBelowContent(template, BoardActions(), onMore = {}) }
}

@Composable
private fun BandBelowContent(
    below: BandBelow,
    actions: BoardActions,
    onMore: () -> Unit,
    enabled: Boolean = true,
    actionsEnabled: Boolean = enabled,
    moreFocus: FocusRequester? = null
) {
    val more: @Composable (Modifier) -> Unit = { modifier ->
        MoreButton(onMore, modifier, moreFocus)
    }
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
        ButtonGroup(
            columns = false,
            buttons = if (below is BandBelow.Actions) {
                gameActions(actions, actionsEnabled, more)
            } else {
                answers(below, actions, enabled, actionsEnabled, more)
            }
        )
    }
}

/**
 * The game actions, [stacked] below the board (C35): Agree draw, Resign and More, as [columns]
 * of full-width buttons or one row, right under your strip, never moving and never replaced.
 * While anything else is in hand, Agree draw and Resign pause in place; More keeps its place
 * but isn't shown while a decision, a promotion or a failed save waits, or once the match is
 * over (C31).
 */
@Composable
private fun StackedActions(
    below: BandBelow,
    columns: Boolean,
    state: LocalGameUiState,
    actions: BoardActions,
    onMore: () -> Unit,
    moreFocus: FocusRequester
) {
    val playing = below is BandBelow.Actions
    val moreShown = playing || below == BandBelow.NextSteps
    val minHeight = if (columns) CuteTheme.sizes.buttonH else CuteTheme.sizes.tapMin
    key(below) {
        val more: @Composable (Modifier) -> Unit = { modifier ->
            if (moreShown) {
                MoreButton(onMore, modifier, moreFocus, minHeight)
            } else if (columns) {
                TallestOf(listOf { MoreButton({}, minHeight = minHeight) }, modifier) {}
            } else {
                Box(modifier)
            }
        }
        ButtonGroup(
            columns,
            gameActions(
                actions,
                enabled = playing &&
                    state.saveStatus.enablesGameActions &&
                    state.confirmation == null,
                more = more,
                minHeight = minHeight
            ),
            Modifier.padding(
                start = CuteTheme.spacing.space3,
                end = CuteTheme.spacing.space3,
                top = CuteTheme.spacing.space2
            )
        )
    }
}

/**
 * What comes to you, [stacked] after the band above (C35): the answers, Cancel, Retry or the
 * next steps, as [columns] of full-width buttons or one row; nothing while playing. As in the
 * one row, each [below] and [eyebrow] gets new controls (C32).
 */
@Composable
private fun StackedAnswers(
    below: BandBelow,
    eyebrow: Eyebrow?,
    columns: Boolean,
    state: LocalGameUiState,
    actions: BoardActions
) {
    if (below is BandBelow.Actions) return
    key(below, eyebrow) {
        ButtonGroup(
            columns,
            answers(
                below,
                actions,
                enabled = state.saveStatus.enablesGameActions,
                actionsEnabled = state.saveStatus.enablesGameActions && state.confirmation == null
            ),
            Modifier.padding(
                start = CuteTheme.spacing.space3,
                end = CuteTheme.spacing.space3,
                top = CuteTheme.spacing.space4,
                bottom = CuteTheme.spacing.space4
            )
        )
    }
}

/** Agree draw, Resign, then [more], paused unless [enabled]. */
private fun gameActions(
    actions: BoardActions,
    enabled: Boolean,
    more: @Composable (Modifier) -> Unit,
    minHeight: Dp? = null
): List<@Composable (Modifier) -> Unit> = listOf(
    { modifier ->
        ActionButton(
            stringResource(R.string.agree_draw),
            actions.onAgreeDraw,
            modifier,
            enabled,
            minHeight ?: CuteTheme.sizes.tapMin
        )
    },
    { modifier ->
        ActionButton(
            stringResource(R.string.resign),
            actions.onResign,
            modifier,
            enabled,
            minHeight ?: CuteTheme.sizes.tapMin
        )
    },
    more
)

/**
 * What replaces the game actions for [below]: Take and Decline, Continue and Stop, Cancel,
 * Retry, or the next steps after a game, with [more] beside Next game and New match when given.
 */
private fun answers(
    below: BandBelow,
    actions: BoardActions,
    enabled: Boolean,
    actionsEnabled: Boolean,
    more: (@Composable (Modifier) -> Unit)? = null
): List<@Composable (Modifier) -> Unit> = when (below) {
    BandBelow.Actions -> emptyList()
    is BandBelow.DoubleAnswers -> listOf(
        { modifier ->
            AnswerButton(
                stringResource(R.string.take),
                stringResource(R.string.play_for, points(below.stake * 2)),
                actions.onTake,
                modifier,
                enabled
            )
        },
        { modifier ->
            AnswerButton(
                stringResource(R.string.decline),
                declineConsequence(below),
                actions.onDecline,
                modifier,
                enabled
            )
        }
    )
    is BandBelow.AutomaticAnswers -> listOf(
        { modifier ->
            AnswerButton(
                stringResource(R.string.automatic_continue),
                stringResource(R.string.automatic_continue_effect, points(below.stake * 2)),
                { actions.onAutomaticAnswer(true) },
                modifier,
                enabled
            )
        },
        { modifier ->
            AnswerButton(
                stringResource(R.string.automatic_stop),
                stringResource(R.string.automatic_stop_effect, pointsTotal(below.stake).shown),
                { actions.onAutomaticAnswer(false) },
                modifier,
                enabled
            )
        }
    )
    is BandBelow.CancelPromotion -> listOf { modifier ->
        ActionButton(
            stringResource(R.string.promotion_cancel, below.square.name),
            actions.onPromotionCancelled,
            modifier
        )
    }
    BandBelow.Retry -> listOf { modifier ->
        NextStepButton(stringResource(R.string.retry), actions.onRetry, modifier)
    }
    BandBelow.NextSteps -> listOfNotNull(
        { modifier: Modifier ->
            NextStepButton(
                stringResource(R.string.next_game),
                actions.onNextGame,
                modifier,
                actionsEnabled
            )
        },
        { modifier: Modifier ->
            ActionButton(
                stringResource(R.string.new_match),
                actions.onNewMatch,
                modifier,
                actionsEnabled
            )
        },
        more
    )
    BandBelow.MatchOverSteps -> listOf(
        { modifier ->
            NextStepButton(
                stringResource(R.string.new_match),
                actions.onNewMatch,
                modifier,
                actionsEnabled
            )
        },
        { modifier -> ActionButton(stringResource(R.string.home), actions.onHome, modifier) }
    )
}

/** More, which takes focus back, where it is, when the sheet closes (C33). */
@Composable
private fun MoreButton(
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    minHeight: Dp = CuteTheme.sizes.tapMin
) = ActionButton(
    stringResource(R.string.more),
    onMore,
    if (focus == null) modifier else modifier.focusRequester(focus).focusInPlace(),
    minHeight = minHeight
)

/**
 * What the cube does now (local-game, The cube as the control): offer while it is live on its
 * player's move, take or decline while an offer waits in the centre, and nothing otherwise, nor
 * while a confirmation, a promotion or a save is in hand.
 */
@Composable
private fun cubeControls(
    cube: CubeView,
    state: LocalGameUiState,
    targets: CubeTargets,
    actions: BoardActions
): CubeControls? {
    val enabled = state.saveStatus.enablesGameActions &&
        state.confirmation == null &&
        state.promotion == null
    val margin = with(LocalDensity.current) { CUBE_DROP_MARGIN.toPx() }
    return when {
        !enabled -> null
        cube.place == CubePlace.Centre -> {
            val take = stringResource(R.string.take)
            val decline = stringResource(R.string.decline)
            CubeControls(
                activateLabel = take,
                activate = actions.onTake,
                actions = listOf(
                    CustomAccessibilityAction(take) { actions.onTake().let { true } },
                    CustomAccessibilityAction(decline) { actions.onDecline().let { true } }
                ),
                // The responder's strip is at the bottom, facing them; the offerer's at the top.
                dropAt = { point ->
                    when {
                        targets.nearStrip(top = false, point, margin) -> actions.onTake
                        targets.nearStrip(top = true, point, margin) -> actions.onDecline
                        else -> null
                    }
                }
            )
        }
        cube.state == CubeState.Live -> {
            val offer = stringResource(R.string.offer_double)
            CubeControls(
                activateLabel = offer,
                activate = actions.onOfferDouble,
                actions = listOf(
                    CustomAccessibilityAction(offer) { actions.onOfferDouble().let { true } }
                ),
                dropAt = { point -> actions.onOfferDouble.takeIf { targets.overBoard(point) } }
            )
        }
        else -> null
    }
}

/** The cube's hint while it is live on its player's move, or while an offer waits. */
@Composable
private fun cubeHint(cube: CubeView, game: GameRecord, controls: CubeControls?): String? = when {
    controls == null -> null
    cube.place == CubePlace.Centre ->
        stringResource(R.string.cube_answer_hint, sideName(game.cube.offerer(game.position)))
    else -> stringResource(R.string.cube_hint, cube.stake * 2)
}

/** A cube let go this near a strip counts as let go on it (design: The cube, Gestures). */
private val CUBE_DROP_MARGIN = 24.dp

@Composable
internal fun declineConsequence(answers: BandBelow.DoubleAnswers): String = stringResource(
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
            NextStepButton(
                text.action,
                actions.onConfirm,
                Modifier.weight(1f).fillMaxHeight().testTag("confirm-action"),
                minHeight = CuteTheme.sizes.tapMin
            )
            ActionButton(
                stringResource(R.string.keep_playing),
                actions.onCancel,
                Modifier.weight(1f).fillMaxHeight().testTag("keep-playing")
            )
        }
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
        NextStepButton(
            stringResource(R.string.retry),
            actions.onRetry,
            Modifier.fillMaxWidth(),
            enabled = state.confirmation == null
        )
        ActionButton(
            stringResource(R.string.new_match),
            actions.onNewMatch,
            Modifier.fillMaxWidth(),
            enabled = state.confirmation == null,
            minHeight = CuteTheme.sizes.buttonH
        )
    }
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
