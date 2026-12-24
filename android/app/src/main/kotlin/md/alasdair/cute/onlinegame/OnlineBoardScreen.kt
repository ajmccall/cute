package md.alasdair.cute.onlinegame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.game.ActionButton
import md.alasdair.cute.game.Answer
import md.alasdair.cute.game.ButtonGroup
import md.alasdair.cute.game.ChessBoard
import md.alasdair.cute.game.ConfirmPanel
import md.alasdair.cute.game.ConfirmText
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
import md.alasdair.cute.game.answerButtons
import md.alasdair.cute.game.automaticAnswers
import md.alasdair.cute.game.bareTotal
import md.alasdair.cute.game.boardSummary
import md.alasdair.cute.game.cancelPromotionButtons
import md.alasdair.cute.game.cubeControls
import md.alasdair.cute.game.cubeHint
import md.alasdair.cute.game.cubeLabel
import md.alasdair.cute.game.doubleAnswers
import md.alasdair.cute.game.drawAnswers
import md.alasdair.cute.game.lowerFirst
import md.alasdair.cute.game.pointsOnButton
import md.alasdair.cute.game.pointsTotal
import md.alasdair.cute.game.promptText
import md.alasdair.cute.game.rememberMore
import md.alasdair.cute.game.resignConfirmText
import md.alasdair.cute.game.retryButtons
import md.alasdair.cute.game.sideName
import md.alasdair.cute.game.strip
import md.alasdair.cute.game.within
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.localgame.data.materialAdvantage
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.components.TapSafeguarded
import md.alasdair.cute.ui.theme.CuteTheme

/** What the online board's controls do; the screen decides when each is live. */
class OnlineActions(
    val onMove: (Move) -> Unit = {},
    val onOfferDraw: () -> Unit = {},
    val onOfferDouble: () -> Unit = {},
    val onAnswerDouble: (take: Boolean) -> Unit = {},
    val onAnswerAutomatic: (continuePlay: Boolean) -> Unit = {},
    val onAcceptDraw: () -> Unit = {},
    val onDeclineDraw: () -> Unit = {},
    /** Resigns, once the confirmation over the board has asked first. */
    val onResign: () -> Unit = {},
    val onRetry: () -> Unit = {},
    /** Play again at match over, or a fresh start from a gone match: returns to Online play. */
    val onPlayAgain: () -> Unit = {},
    val onNextGame: () -> Unit = {},
    /** Leaves the match, once the confirmation over the board has asked first. */
    val onLeaveMatch: () -> Unit = {},
    val onHome: () -> Unit
)

/** Which confirmation is open over the board. */
private enum class OnlineConfirmation { Resign, LeaveMatch }

/**
 * The online board (design: GameScreen, online; online-game, Screens and surfaces) from this
 * phone's point of view: the shared game screen with your strip at the bottom, and the band
 * below with the actions row, Offer draw, Resign and More, over the answer row, where
 * everything that comes to you appears. The cube is the doubling control. A move sent shows on
 * its new square, marked as not confirmed, until the service replies (online-game#C38). Resign
 * and Leave match ask first over the board; More opens as a sheet, with Leave match while the
 * match isn't over. The screen has its own tap safeguard (local-game#C32).
 */
@Composable
fun OnlineBoardScreen(
    state: OnlineGameState,
    actions: OnlineActions,
    modifier: Modifier = Modifier
) {
    TapSafeguarded { guard -> OnlineBoardContent(state, actions, modifier.then(guard)) }
}

@Composable
private fun OnlineBoardContent(state: OnlineGameState, actions: OnlineActions, modifier: Modifier) {
    val game = state.game ?: return
    val seat = state.seat ?: return
    val position = game.position ?: return
    val current = state.connection == Connection.Current
    // What is being chosen lasts while the position and what waits on it do, so a declined draw
    // offer, which changes neither, leaves it (online-game#C55). A running Clock at zero ends it,
    // as the board pauses until the service decides (online-game#C69).
    val clocks = rememberOnlineClockState(game.clocks, seat, game.id)
    val ranOut = clocks.ranOut
    // Zero reached offline changes the band's last line alone, so that alone is announced
    // (online-game#C38).
    val offline = state.connection == Connection.Disconnected
    val ranOutBefore = remember(game.id, offline) { ranOut }
    val newLine = stringResource(R.string.online_offline_zero)
        .takeIf { offline && ranOut && !ranOutBefore }
    val choosing = listOf(game.id, position, game.state, current, ranOut)
    var selection by remember(choosing) { mutableStateOf<Square?>(null) }
    var promotion by remember(choosing) { mutableStateOf<List<Move>>(emptyList()) }
    val promoting = promotion.firstOrNull()
    var confirming by rememberSaveable { mutableStateOf<OnlineConfirmation?>(null) }
    val more = rememberMore()
    val unconfirmed = OnlineBoardView.of(state, promoting?.from, ranOut) ?: return
    // A confirmation stays open only while its action could act on it.
    val canConfirm = when (confirming) {
        OnlineConfirmation.Resign -> unconfirmed.resignLive
        OnlineConfirmation.LeaveMatch -> current && game.canLeaveMatch
        null -> false
    }
    val closeConfirmation = { confirming = null }
    LaunchedEffect(canConfirm) { if (!canConfirm) closeConfirmation() }
    // Back cancels the promotion choice, as Cancel does, and closes the confirmation, as its
    // way back does, before it leaves the board.
    BackHandler(enabled = promoting != null) { promotion = emptyList() }
    BackHandler(enabled = confirming != null) { closeConfirmation() }
    val confirmOpen = confirming != null && canConfirm
    val view = if (confirmOpen) unconfirmed.whileConfirming() else unconfirmed
    // An open draw offer is announced in full once, then only the turn and any check (C58).
    val turnBesideOffer = view.above.withoutOffer()?.let { onlineAboveText(it, seat).spoken }
    val offerAnnounced =
        announcedBefore(game.pendingDraw?.offerId, view.above, says = turnBesideOffer != null)
    val above = onlineAboveText(view.above, seat, offerAnnounced)
    val offered = view.above.headline is OnlineHeadline.DrawOffered
    val prompt = turnBesideOffer.takeIf { offerAnnounced }
        ?: decisionAnswers(view.answers.takeIf { it !is OnlineAnswers.Draw || offered }, actions)
            ?.let {
                if (offered) {
                    drawOfferedText("${above.headline.spoken} $turnBesideOffer", it)
                } else {
                    promptText(above.spoken, it)
                }
            }
    val targets = remember { CubeTargets() }
    val controls = cubeControls(
        view.cube,
        answering = view.cubeAnswers,
        targets,
        onOffer = actions.onOfferDouble,
        onTake = { actions.onAnswerDouble(true) },
        onDecline = { actions.onAnswerDouble(false) }
    )
    val movesFrom = { from: Square -> game.legalMoves.filter { it.from == from } }
    val advantage = position.materialAdvantage()
    val opponent = seat.opponent
    val opponentShortName = game.names.of(opponent) ?: sideName(opponent)
    val opponentName = game.names.of(opponent)
        ?.let { stringResource(R.string.online_opponent_identity, it, sideName(opponent)) }
        ?: sideName(opponent)
    val you = stringResource(R.string.online_you)
    val youSpoken = stringResource(R.string.online_you_spoken, sideName(seat))
    val onCancelPromotion = { promotion = emptyList() }
    val onResign = { confirming = OnlineConfirmation.Resign }
    val onLeaveMatch = { confirming = OnlineConfirmation.LeaveMatch }
    GameScreenLayout(
        bottom = seat,
        actionLabels = onlineActionLabels(),
        cube = GameCube(
            view.cube,
            label = cubeLabel(view.cube, you = seat),
            hint = cubeHint(view.cube, controls, offerer = opponent),
            controls = controls,
            targets = targets
        ),
        above = GameBandAbove(
            above,
            prompt,
            // A draw offer leaves focus on the board, as play goes on.
            promptOf = view.above.takeIf { turnBesideOffer == null },
            templates = onlineAboveTemplates(seat, game.names),
            quiet = newLine != null
        ),
        below = GameBandBelow(
            template = { OnlineBandBelowTemplate() },
            row = {
                OnlineBandBelow(view, actions, onCancelPromotion, onResign, onLeaveMatch, more)
            },
            actions = { columns, rowModifier ->
                ActionsRow(view, columns, actions.onOfferDraw, onResign, more, rowModifier)
            },
            answers = { columns, rowModifier ->
                AnswerRow(view, columns, actions, onCancelPromotion, onLeaveMatch, rowModifier)
            }
        ),
        strip = { side, twoLines, cubeSlot, stripModifier ->
            val yours = side == seat
            val total = if (yours) view.yourTotal else view.opponentTotal
            val spokenName = stringResource(
                R.string.online_strip_spoken,
                if (yours) youSpoken else opponentName,
                pointsTotal(total).spoken
            )
            GameStrip(
                side = side,
                name = if (yours) you else opponentName,
                captures = game.captures,
                advantage = advantage,
                tag = stringResource(R.string.online_not_confirmed)
                    .takeIf { yours && view.notConfirmed },
                cube = cubeSlot,
                modifier = stripModifier,
                nameSpoken = spokenName,
                shortName = opponentShortName.takeIf { !yours },
                twoLines = twoLines,
                score = bareTotal(total).shown,
                clock = {
                    OnlineClock(
                        clocks,
                        side,
                        if (yours) view.yourClock else view.opponentClock,
                        newLine,
                        large = twoLines
                    )
                }
            )
        },
        board = {
            ChessBoard(
                position = view.position,
                bottomSide = seat,
                selection = selection,
                destinations = selection?.let(movesFrom).orEmpty().map { it.to }.toSet(),
                enabled = view.canMove,
                onSquareTapped = { square ->
                    // Read as it is now: a drag can lift a piece and let go within one frame.
                    val chosen = selection?.let(movesFrom).orEmpty().filter { it.to == square }
                    if (chosen.any { it.promotion != null }) {
                        // The pawn stays selected, for if the choice is cancelled.
                        promotion = chosen.filter { it.promotion != null }
                    } else if (chosen.isNotEmpty()) {
                        selection = null
                        actions.onMove(chosen.first())
                    } else {
                        selection = square.takeIf { movesFrom(it).isNotEmpty() }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                check = view.check,
                locked = view.locked,
                summary = boardSummary(seat, above.summaryHeadline, view.position),
                unconfirmed = view.unconfirmed,
                movesFrom = movesFrom,
                onSelectionCleared = { selection = null }
            )
        },
        modifier = modifier.background(CuteTheme.colors.paper),
        promotion = {
            if (promoting != null) {
                PromotionChoice(promoting.to, seat, seat) { type ->
                    val move = promotion.firstOrNull { it.promotion == type }
                    promotion = emptyList()
                    selection = null
                    move?.let(actions.onMove)
                }
            }
        },
        confirmation = if (confirmOpen) {
            { panelModifier ->
                val resigning = confirming == OnlineConfirmation.Resign
                ConfirmPanel(
                    if (resigning) {
                        resignConfirmText(seat, game.stake, game.awardEndsMatch(seat.opponent))
                    } else {
                        leaveMatchText()
                    },
                    onConfirm = {
                        closeConfirmation()
                        if (resigning) actions.onResign() else actions.onLeaveMatch()
                    },
                    onCancel = closeConfirmation,
                    panelModifier
                )
            }
        } else {
            null
        }
    )
    if (more.open) {
        OnlineMoreSheet(
            onLeaveMatch = {
                more.close()
                onLeaveMatch()
            }.takeIf { game.canLeaveMatch },
            // It asks first only while the connection can confirm it.
            leaveMatchEnabled = current,
            onDone = more::done
        )
    }
}

/**
 * Whether the open draw offer [offerId] was announced by a band before [above] since the board
 * opened, given whether this one [says] it.
 */
@Composable
private fun announcedBefore(offerId: String?, above: OnlineAbove, says: Boolean): Boolean {
    var said by remember(offerId) { mutableStateOf(false) }
    val before = remember(offerId, above) { said }
    SideEffect { if (says) said = true }
    return before
}

/** The Leave match confirmation (`confirmLeaveMatch`). */
@Composable
private fun leaveMatchText() = ConfirmText(
    stringResource(R.string.online_leave_match),
    stringResource(R.string.online_confirm_leave_match),
    stringResource(R.string.online_confirm_leave_match_consequence),
    stringResource(R.string.online_leave_match)
)

/**
 * Take and Decline, Continue and Stop, or Accept draw and Decline draw, while [answers] is a
 * decision that comes to you.
 */
@Composable
private fun decisionAnswers(answers: OnlineAnswers?, actions: OnlineActions): List<Answer>? =
    when (answers) {
        is OnlineAnswers.Double -> {
            val decline = pointsOnButton(halves = answers.stake * 2, units = false).within(
                if (answers.endsMatch) R.string.online_lose_match else R.string.online_lose
            )
            doubleAnswers(
                answers.stake,
                decline,
                lowerFirst(decline.spoken),
                onTake = { actions.onAnswerDouble(true) },
                onDecline = { actions.onAnswerDouble(false) },
                units = false
            )
        }
        is OnlineAnswers.Draw ->
            drawAnswers(answers.stake, actions.onAcceptDraw, actions.onDeclineDraw)
        is OnlineAnswers.Automatic -> automaticAnswers(
            answers.stake,
            answers.proposed,
            onContinue = { actions.onAnswerAutomatic(true) },
            onStop = { actions.onAnswerAutomatic(false) },
            units = false
        )
        else -> null
    }

/**
 * What you can do (design: GameScreen, below, online): the actions row, Resign and More, 8
 * under your strip, and below it the answer row, bottom-aligned, as tall as the tallest thing
 * it ever holds. The rows never overlap, so nothing that comes to you appears where a game
 * action is (online-game#C36).
 */
@Composable
private fun OnlineBandBelow(
    view: OnlineBoardView,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit,
    onResign: () -> Unit,
    onLeaveMatch: () -> Unit,
    more: MoreState
) {
    OnlineBandBelowLayout(
        actionsRow = { ActionsRow(view, false, actions.onOfferDraw, onResign, more) },
        answers = { AnswerRow(view, false, actions, onCancelPromotion, onLeaveMatch) }
    )
}

/** The band below as tall as it ever is, measured to decide the stacked layout. */
@Composable
private fun OnlineBandBelowTemplate() = OnlineBandBelowLayout(
    actionsRow = {
        ButtonGroup(
            false,
            listOf(
                { modifier ->
                    ActionButton(stringResource(R.string.online_draw_open), {}, modifier)
                },
                { modifier -> ActionButton(stringResource(R.string.resign), {}, modifier) },
                { modifier -> MoreButton(null, modifier) }
            )
        )
    },
    answers = {}
)

@Composable
private fun OnlineBandBelowLayout(
    actionsRow: @Composable () -> Unit,
    answers: @Composable () -> Unit
) {
    val spacing = CuteTheme.spacing
    Column(
        Modifier.fillMaxWidth().padding(
            start = spacing.space3,
            end = spacing.space3,
            top = spacing.space2,
            bottom = spacing.space2
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.space2)
    ) {
        actionsRow()
        val templates: List<@Composable () -> Unit> = listOf(
            OnlineAnswers.Double(32, endsMatch = true),
            OnlineAnswers.Automatic(32, 64),
            OnlineAnswers.Draw(64),
            OnlineAnswers.Retry,
            OnlineAnswers.CancelPromotion(Square.of("a7")),
            OnlineAnswers.BetweenGames(nextGame = true),
            OnlineAnswers.NextSteps
        ).map { template ->
            {
                ButtonGroup(
                    false,
                    onlineAnswerButtons(template, true, OnlineActions(onHome = {}), {}, {})
                )
            }
        }
        TallestOf(templates, Modifier.testTag("answers")) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) { answers() }
        }
    }
}

/**
 * The longest each online game action reads, in their order (online-game, Interface text:
 * offerDraw), so the layout is the same whether or not a draw offer is open.
 */
@Composable
private fun onlineActionLabels() =
    listOf(R.string.online_draw_open, R.string.resign, R.string.more).map { stringResource(it) }

/**
 * The actions row (online-game#C36): Offer draw, live only as online-game#C51 allows and reading
 * Draw offered while your offer is open, Resign, live on either player's turn while nothing
 * waits, each otherwise paused in place, and More, always live; as [columns] of full-width
 * buttons at the largest text sizes. Offer draw sends at once.
 * Each becomes a new control whenever it changes, so a touch already on it can't act on it
 * (local-game#C32).
 */
@Composable
private fun ActionsRow(
    view: OnlineBoardView,
    columns: Boolean,
    onOfferDraw: () -> Unit,
    onResign: () -> Unit,
    more: MoreState,
    modifier: Modifier = Modifier
) {
    val minHeight = if (columns) CuteTheme.sizes.buttonH else CuteTheme.sizes.tapMin
    ButtonGroup(
        columns,
        listOf(
            { buttonModifier ->
                key(view.offerDrawLive) {
                    ActionButton(
                        stringResource(
                            if (view.drawOfferOpen) {
                                R.string.online_draw_open
                            } else {
                                R.string.online_offer_draw
                            }
                        ),
                        onOfferDraw,
                        buttonModifier,
                        enabled = view.offerDrawLive,
                        minHeight = minHeight
                    )
                }
            },
            { buttonModifier ->
                key(view.resignLive) {
                    ActionButton(
                        stringResource(R.string.resign),
                        onResign,
                        buttonModifier,
                        enabled = view.resignLive,
                        minHeight = minHeight
                    )
                }
            },
            { buttonModifier -> MoreButton(more, buttonModifier, minHeight) }
        ),
        modifier.testTag("actions")
    )
}

/**
 * The answer row (online-game#C36): what comes to you, as [columns] or one row, or nothing.
 * What it holds for each prompt are new controls, never the last ones reused, so a touch on
 * one can't act on the next (local-game#C32).
 */
@Composable
private fun AnswerRow(
    view: OnlineBoardView,
    columns: Boolean,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit,
    onLeaveMatch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val answers = view.answers ?: return
    key(answers, view.answersLive) {
        ButtonGroup(
            columns,
            onlineAnswerButtons(
                answers,
                view.answersLive,
                actions,
                onCancelPromotion,
                onLeaveMatch
            ),
            modifier
        )
    }
}

/**
 * The buttons for [answers]: Take and Decline, Continue and Stop, Accept draw and Decline draw,
 * each with its consequence;
 * Retry; Cancel during promotion; Next game and Leave match between games; or Play again and
 * Home at match over.
 */
@Composable
private fun onlineAnswerButtons(
    answers: OnlineAnswers,
    live: Boolean,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit,
    onLeaveMatch: () -> Unit
): List<@Composable (Modifier) -> Unit> = when (answers) {
    is OnlineAnswers.Double, is OnlineAnswers.Automatic, is OnlineAnswers.Draw ->
        answerButtons(decisionAnswers(answers, actions).orEmpty(), live)
    OnlineAnswers.Retry -> retryButtons(actions.onRetry)
    is OnlineAnswers.CancelPromotion -> cancelPromotionButtons(answers.square, onCancelPromotion)
    is OnlineAnswers.BetweenGames -> {
        val leave: @Composable (Modifier) -> Unit = { modifier ->
            ActionButton(
                stringResource(R.string.online_leave_match),
                onLeaveMatch,
                modifier,
                enabled = live
            )
        }
        val next: @Composable (Modifier) -> Unit = { modifier ->
            NextStepButton(
                stringResource(R.string.online_next_game),
                actions.onNextGame,
                modifier,
                live
            )
        }
        if (answers.nextGame) listOf(next, leave) else listOf(leave)
    }
    OnlineAnswers.NextSteps -> listOf(
        { modifier ->
            NextStepButton(
                stringResource(R.string.online_play_again),
                actions.onPlayAgain,
                modifier,
                live
            )
        },
        { modifier -> ActionButton(stringResource(R.string.home), actions.onHome, modifier) }
    )
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun OnlineBoardScreenPreview() {
    CuteTheme {
        OnlineBoardScreen(
            OnlineGameState(
                game = previewGame(),
                seat = Side.Black,
                connection = Connection.Current
            ),
            OnlineActions(onHome = {})
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun OnlineAnswerBoardScreenPreview() {
    CuteTheme {
        OnlineBoardScreen(
            OnlineGameState(
                game = previewGame().copy(
                    state = Snapshot.State.AwaitingDouble,
                    stake = 4,
                    nextDoubler = Side.White,
                    pendingDouble = PendingDouble(Side.White, Side.Black)
                ),
                seat = Side.Black,
                connection = Connection.Current
            ),
            OnlineActions(onHome = {})
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun OnlineFinishedBoardScreenPreview() {
    CuteTheme {
        OnlineBoardScreen(
            OnlineGameState(
                game = previewGame().copy(
                    state = Snapshot.State.BetweenGames,
                    stake = 4,
                    result = GameResult(Side.Black, EndReason.DoubleDeclined)
                ),
                seat = Side.Black,
                connection = Connection.Current
            ),
            OnlineActions(onHome = {})
        )
    }
}

private fun previewGame() = Snapshot(
    id = "preview",
    match = OnlineMatch("preview-match", MatchScore.TARGET, MatchScore.Zero, null, null),
    revision = 1,
    state = Snapshot.State.Playing,
    position = Position.Opening,
    inCheck = false,
    stake = 1,
    nextDoubler = null,
    captures = Captures(white = listOf(PieceType.Pawn), black = emptyList()),
    legalMoves = emptyList(),
    names = SeatNames("Grace", "Ada")
)
