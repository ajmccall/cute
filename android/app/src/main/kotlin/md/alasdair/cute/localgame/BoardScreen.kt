package md.alasdair.cute.localgame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.legalMovesFrom
import md.alasdair.cute.game.ActionButton
import md.alasdair.cute.game.Answer
import md.alasdair.cute.game.BandAboveText
import md.alasdair.cute.game.ButtonGroup
import md.alasdair.cute.game.ChessBoard
import md.alasdair.cute.game.ConfirmPanel
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeTargets
import md.alasdair.cute.game.GameBandAbove
import md.alasdair.cute.game.GameBandBelow
import md.alasdair.cute.game.GameCube
import md.alasdair.cute.game.GameScreenLayout
import md.alasdair.cute.game.GameStrip
import md.alasdair.cute.game.MoreButton
import md.alasdair.cute.game.MoreState
import md.alasdair.cute.game.NextStepButton
import md.alasdair.cute.game.PromotionChoice
import md.alasdair.cute.game.actionsNeedColumn
import md.alasdair.cute.game.answerButtons
import md.alasdair.cute.game.automaticAnswers
import md.alasdair.cute.game.bareTotal
import md.alasdair.cute.game.boardSummary
import md.alasdair.cute.game.cancelPromotionButtons
import md.alasdair.cute.game.cubeControls
import md.alasdair.cute.game.cubeHint
import md.alasdair.cute.game.cubeLabel
import md.alasdair.cute.game.doubleAnswers
import md.alasdair.cute.game.plain
import md.alasdair.cute.game.points
import md.alasdair.cute.game.promptText
import md.alasdair.cute.game.rememberMore
import md.alasdair.cute.game.retryButtons
import md.alasdair.cute.game.sideName
import md.alasdair.cute.game.strip
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.OutsideGameScreen
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.components.TapSafeguarded
import md.alasdair.cute.ui.components.TopBarTitle
import md.alasdair.cute.ui.theme.CuteTheme

/** The Pass-and-play board destination. [onHome] goes Home, as Back does. */
@Composable
fun BoardRoute(onHome: () -> Unit, viewModel: LocalGameViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BoardScreen(
        state = state,
        actions = BoardActions(
            onSquareTapped = viewModel::onSquareTapped,
            onSelectionCleared = viewModel::onSelectionCleared,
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
    val onSelectionCleared: () -> Unit = {},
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
    val onHome: () -> Unit
)

/**
 * The Pass-and-play game screen (design: GameScreen; local-game, The game screen), titled
 * Pass-and-play in the top app bar: the shared game screen with the ledger under the band above
 * and White and Black named by colour. Confirmations open over the board and promotion on it;
 * More opens as a sheet. With no game to show, a saved game that couldn't be read is reported
 * on its own.
 */
@Composable
fun BoardScreen(state: LocalGameUiState, actions: BoardActions, modifier: Modifier = Modifier) {
    TopBarTitle(stringResource(R.string.home_local))
    TapSafeguarded { guard -> BoardScreenContent(state, actions, modifier.then(guard)) }
}

@Composable
private fun BoardScreenContent(
    state: LocalGameUiState,
    actions: BoardActions,
    modifier: Modifier = Modifier
) {
    val more = rememberMore()
    val game = state.game
    val screen = GameScreen.of(state)
    BackHandler(enabled = state.promotion != null) { actions.onPromotionCancelled() }
    BackHandler(enabled = state.confirmation != null) { actions.onCancel() }
    Box(modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
        when {
            game != null && screen != null -> PassAndPlayGame(state, game, screen, actions, more)
            state.loading -> Unit
            else -> ReadFailure(state, actions)
        }
        if (more.open && screen?.moreAvailable == true) {
            PassAndPlayMoreSheet(
                automaticDoubles = state.automaticDoubles,
                switchEnabled = state.saveStatus.enablesSwitch,
                onAutomaticDoublesChanged = actions.onAutomaticDoublesChanged,
                onNewMatch = {
                    more.close()
                    actions.onNewMatch()
                },
                onDone = more::done
            )
        }
    }
}

@Composable
private fun PassAndPlayGame(
    state: LocalGameUiState,
    game: GameRecord,
    screen: GameScreen,
    actions: BoardActions,
    more: MoreState
) {
    val bottom = state.bottomSide
    val above = bandAboveText(screen, game)
    val prompt = decisionAnswers(screen.below, actions)?.let { promptText(above.spoken, it) }
    val targets = remember { CubeTargets() }
    val cube = screen.cube
    val controls = cube?.takeIf { state.cubeEnabled }?.let {
        cubeControls(
            it,
            answering = it.place == CubePlace.Centre,
            targets,
            onOffer = actions.onOfferDouble,
            onTake = actions.onTake,
            onDecline = actions.onDecline
        )
    }
    val ledger = ledgerText(game.matchScore)
    val actionLabels = listOf(R.string.agree_draw, R.string.resign, R.string.more)
        .map { stringResource(it) }
    GameScreenLayout(
        bottom = bottom,
        needColumns = { width -> actionsNeedColumn(actionLabels, width) },
        cube = GameCube(
            cube,
            label = cube?.let { cubeLabel(it) }.orEmpty(),
            hint = cube?.let { cubeHint(it, controls, game.cube.offerer(game.position)) },
            controls = controls,
            targets = targets
        ),
        above = GameBandAbove(
            above,
            prompt,
            promptOf = screen.above,
            templates = bandAboveTemplates(),
            footer = { rows ->
                Ledger(ledger, Modifier.padding(top = CuteTheme.spacing.space2), rows)
            }
        ),
        below = GameBandBelow(
            template = { TallestOf(bandBelowTemplates()) {} },
            row = { OneRowBandBelow(screen, state, actions, more) },
            actions = { columns, modifier ->
                StackedActions(screen.below, columns, state, actions, more, modifier)
            },
            answers = { columns, modifier ->
                StackedAnswers(screen, columns, state, actions, modifier)
            }
        ),
        strip = { side, twoLines, cubeSlot, modifier ->
            GameStrip(
                side = side,
                name = sideName(side),
                captures = game.captures,
                advantage = game.materialAdvantage,
                tag = stringResource(R.string.to_move).takeIf { screen.toMove == side },
                cube = cubeSlot,
                modifier = modifier,
                twoLines = twoLines
            )
        },
        board = {
            ChessBoard(
                position = game.position,
                bottomSide = bottom,
                selection = state.selection,
                destinations = state.destinations,
                enabled = game.canPlay && state.actionsEnabled,
                onSquareTapped = actions.onSquareTapped,
                modifier = Modifier.fillMaxSize(),
                check = screen.check,
                locked = screen.locked || state.confirmation != null,
                summary = boardSummary(bottom, above.summaryHeadline, game.position),
                movesFrom = { from ->
                    // The board does nothing while a promotion is chosen.
                    if (state.promotion == null) game.position.legalMovesFrom(from) else emptyList()
                },
                onSelectionCleared = actions.onSelectionCleared
            )
        },
        promotion = {
            state.promotion?.let { move ->
                PromotionChoice(
                    move.to,
                    game.position.sideToMove,
                    bottom,
                    onChosen = actions.onPromotionChosen
                )
            }
        },
        confirmation = state.confirmation?.let { confirmation ->
            { modifier ->
                ConfirmPanel(
                    confirmText(confirmation, game),
                    actions.onConfirm,
                    actions.onCancel,
                    modifier
                )
            }
        }
    )
}

/**
 * The tallest things the band above ever holds, at this width and text size: a turn in check
 * after a take at 64, a double at 64, an automatic double's line, and a result with the longest
 * reason line.
 */
@Composable
private fun bandAboveTemplates(): List<BandAboveText> {
    val black = sideName(Side.Black)
    val white = sideName(Side.White)
    val total = bareTotal(29).shown
    val oneStopped = stringResource(R.string.ended_one_stopped, black, white)
    return listOf(
        BandAboveText(
            eyebrow = null,
            signal = false,
            headline = plain(stringResource(R.string.turn, black)),
            captions = listOf(
                plain(stringResource(R.string.check)),
                plain(stringResource(R.string.took, white, DoublingCube.MAX_STAKE))
            ),
            reason = null
        ),
        BandAboveText(
            plain(stringResource(R.string.response, black)),
            signal = true,
            headline = plain(stringResource(R.string.doubled, black, DoublingCube.MAX_STAKE)),
            captions = emptyList(),
            reason = null
        ),
        BandAboveText(
            plain(stringResource(R.string.automatic_choose, black)),
            signal = true,
            headline = plain(stringResource(R.string.automatic_title)),
            captions = emptyList(),
            reason = plain(stringResource(R.string.automatic_only_one, points(32)))
        ),
        BandAboveText(
            plain(stringResource(R.string.game_over)),
            signal = false,
            headline = plain(stringResource(R.string.win_points, black, points(32))),
            captions = emptyList(),
            reason = plain("$oneStopped ${stringResource(R.string.reaches, black, total)}")
        ),
        BandAboveText(
            plain(stringResource(R.string.game_over)),
            signal = false,
            headline = plain(stringResource(R.string.match_winner, black)),
            captions = emptyList(),
            reason = plain("$oneStopped ${stringResource(R.string.reaches_match, black, total)}")
        )
    )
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
 * What you can do (design: GameScreen, below): one row, the game actions 8 under the bottom
 * strip, or what replaces them bottom-aligned, as tall as the tallest thing it ever holds.
 * What it holds for each band below and eyebrow are new controls, never the last ones reused,
 * so a touch on White's Continue can't act on Black's in its place (local-game#C32).
 */
@Composable
private fun OneRowBandBelow(
    screen: GameScreen,
    state: LocalGameUiState,
    actions: BoardActions,
    more: MoreState
) {
    TallestOf(bandBelowTemplates()) {
        key(screen.below, screen.above.eyebrow) {
            BandBelowContent(
                screen.below,
                actions = actions,
                more = more,
                enabled = state.saveStatus.enablesGameActions,
                actionsEnabled = state.actionsEnabled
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
    { BandBelowContent(template, BoardActions(onHome = {}), more = null) }
}

@Composable
private fun BandBelowContent(
    below: BandBelow,
    actions: BoardActions,
    more: MoreState?,
    enabled: Boolean = true,
    actionsEnabled: Boolean = enabled
) {
    val moreButton: @Composable (Modifier) -> Unit = { modifier -> MoreButton(more, modifier) }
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
                gameActions(actions, actionsEnabled, moreButton)
            } else {
                answers(below, actions, enabled, actionsEnabled, moreButton)
            }
        )
    }
}

/**
 * The game actions, stacked below the board (C35): Agree draw, Resign and More, as [columns]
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
    more: MoreState,
    modifier: Modifier
) {
    val playing = below is BandBelow.Actions
    val moreShown = playing || below == BandBelow.NextSteps
    val minHeight = if (columns) CuteTheme.sizes.buttonH else CuteTheme.sizes.tapMin
    key(below) {
        val moreButton: @Composable (Modifier) -> Unit = { buttonModifier ->
            if (moreShown) {
                MoreButton(more, buttonModifier, minHeight)
            } else if (columns) {
                TallestOf(listOf { MoreButton(null, minHeight = minHeight) }, buttonModifier) {}
            } else {
                Box(buttonModifier)
            }
        }
        ButtonGroup(
            columns,
            gameActions(
                actions,
                enabled = playing && state.actionsEnabled,
                more = moreButton,
                minHeight = minHeight
            ),
            modifier
        )
    }
}

/**
 * What comes to you, stacked after the band above (C35): the answers, Cancel, Retry or the
 * next steps, as [columns] of full-width buttons or one row; nothing while playing. As in the
 * one row, each band below and eyebrow gets new controls (C32).
 */
@Composable
private fun StackedAnswers(
    screen: GameScreen,
    columns: Boolean,
    state: LocalGameUiState,
    actions: BoardActions,
    modifier: Modifier
) {
    val below = screen.below
    if (below is BandBelow.Actions) return
    key(below, screen.above.eyebrow) {
        ButtonGroup(
            columns,
            answers(
                below,
                actions,
                enabled = state.saveStatus.enablesGameActions,
                actionsEnabled = state.actionsEnabled
            ),
            modifier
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

/** Take and Decline, or Continue and Stop, while [below] is a doubling decision. */
@Composable
private fun decisionAnswers(below: BandBelow, actions: BoardActions): List<Answer>? = when (below) {
    is BandBelow.DoubleAnswers -> {
        val decline = declineConsequence(below)
        doubleAnswers(below.stake, plain(decline), decline, actions.onTake, actions.onDecline)
    }
    is BandBelow.AutomaticAnswers -> automaticAnswers(
        below.stake,
        proposed = below.stake * 2,
        onContinue = { actions.onAutomaticAnswer(true) },
        onStop = { actions.onAutomaticAnswer(false) }
    )
    else -> null
}

/**
 * What replaces the game actions for [below]: Take and Decline, Continue and Stop, Cancel,
 * Retry, or the next steps after a game, with [more] beside Next game and New match when given.
 */
@Composable
private fun answers(
    below: BandBelow,
    actions: BoardActions,
    enabled: Boolean,
    actionsEnabled: Boolean,
    more: (@Composable (Modifier) -> Unit)? = null
): List<@Composable (Modifier) -> Unit> = when (below) {
    BandBelow.Actions -> emptyList()
    is BandBelow.DoubleAnswers, is BandBelow.AutomaticAnswers ->
        answerButtons(decisionAnswers(below, actions).orEmpty(), enabled)
    is BandBelow.CancelPromotion ->
        cancelPromotionButtons(below.square, actions.onPromotionCancelled)
    BandBelow.Retry -> retryButtons(actions.onRetry)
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

@Composable
internal fun declineConsequence(answers: BandBelow.DoubleAnswers): String = stringResource(
    if (answers.declineEndsMatch) R.string.decline_wins_match else R.string.decline_wins,
    sideName(answers.offerer),
    points(answers.stake)
)

/**
 * The saved game couldn't be read (local-game#C5): the failure named, announced, with no
 * board, then Retry and New match, which asks first over it (design: Screens outside a game,
 * 11.1, laid out as 12.2).
 */
@Composable
private fun ReadFailure(state: LocalGameUiState, actions: BoardActions) {
    OutsideGameScreen(
        headline = stringResource(R.string.read_failure),
        headlineModifier = Modifier.testTag("status").semantics {
            liveRegion = LiveRegionMode.Polite
        },
        buttons = {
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
    ) {
        state.confirmation?.let {
            ConfirmPanel(confirmText(it, null), actions.onConfirm, actions.onCancel)
        }
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun BoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(saveStatus = SaveStatus.Idle, game = GameRecord.New),
            actions = BoardActions(onHome = {})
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
            actions = BoardActions(onHome = {})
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
            actions = BoardActions(onHome = {})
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
            actions = BoardActions(onHome = {})
        )
    }
}

/** Stacked below the board (C35): a double to answer at 200% on a 360 × 640 phone. */
@Preview(widthDp = 360, heightDp = 536, fontScale = 2f)
@Composable
private fun StackedBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(
                saveStatus = SaveStatus.Idle,
                game = GameRecord(
                    Position.Opening,
                    result = null,
                    cube = DoublingCube(stake = 4, nextDoubler = Side.White, pending = true),
                    matchScore = MatchScore(18, 22)
                )
            ),
            actions = BoardActions(onHome = {})
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun UnreadableBoardScreenPreview() {
    CuteTheme {
        BoardScreen(
            state = LocalGameUiState(saveStatus = SaveStatus.Idle),
            actions = BoardActions(onHome = {})
        )
    }
}
