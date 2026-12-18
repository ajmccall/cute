package md.alasdair.cute.onlinegame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.ActionButton
import md.alasdair.cute.localgame.BoardFrame
import md.alasdair.cute.localgame.ButtonGroup
import md.alasdair.cute.localgame.CONFIRM_BELOW_FRAME_TOP
import md.alasdair.cute.localgame.CUBE_DROP_MARGIN
import md.alasdair.cute.localgame.ChessBoard
import md.alasdair.cute.localgame.ConfirmPanel
import md.alasdair.cute.localgame.ConfirmText
import md.alasdair.cute.localgame.CubeControl
import md.alasdair.cute.localgame.CubeControls
import md.alasdair.cute.localgame.CubePlace
import md.alasdair.cute.localgame.CubeState
import md.alasdair.cute.localgame.CubeTargets
import md.alasdair.cute.localgame.CubeView
import md.alasdair.cute.localgame.GameColumn
import md.alasdair.cute.localgame.GameStrip
import md.alasdair.cute.localgame.NextStepButton
import md.alasdair.cute.localgame.PromotionChoice
import md.alasdair.cute.localgame.Spoken
import md.alasdair.cute.localgame.StackWhenTight
import md.alasdair.cute.localgame.actionsNeedColumn
import md.alasdair.cute.localgame.boardSummary
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.materialAdvantage
import md.alasdair.cute.localgame.lowerFirst
import md.alasdair.cute.localgame.plain
import md.alasdair.cute.localgame.points
import md.alasdair.cute.localgame.pointsTotal
import md.alasdair.cute.localgame.rememberCubeTravel
import md.alasdair.cute.localgame.strip
import md.alasdair.cute.ui.components.AnswerButton
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.TallestOf
import md.alasdair.cute.ui.components.TapSafeguarded
import md.alasdair.cute.ui.components.focusInPlace
import md.alasdair.cute.ui.theme.CuteTheme

/** What the online board's controls do; the screen decides when each is live. */
class OnlineActions(
    val onMove: (Move) -> Unit = {},
    val onOfferDouble: () -> Unit = {},
    val onAnswerDouble: (take: Boolean) -> Unit = {},
    val onAnswerAutomatic: (continuePlay: Boolean) -> Unit = {},
    /** Resigns, once the confirmation over the board has asked first. */
    val onResign: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onJoinAnother: () -> Unit = {},
    val onHome: () -> Unit = {}
)

/**
 * The online board (design: GameScreen, online; online-game, Screens and surfaces) from this
 * phone's point of view: the band above, the opponent's strip, the board in its frame, your
 * strip, and the band below with the actions row, Resign and More, over the answer row, where
 * everything that comes to you appears. Each band is as tall as the tallest thing it ever
 * holds, so the board keeps its place in every state; when the bands can't fit round the
 * full-width board, both stack below it (local-game#C35). The cube is the doubling control. A
 * move is only an intent: the board shows the confirmed position until the service confirms
 * it. Resign asks first over the board; More opens as a sheet. The screen has its own tap
 * safeguard (local-game#C32).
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
    var selection by remember(game.id, game.revision, current) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, current) {
        mutableStateOf<List<Move>>(emptyList())
    }
    val promoting = promotion.firstOrNull()
    var confirming by rememberSaveable { mutableStateOf(false) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var moreClosed by remember { mutableIntStateOf(0) }
    val moreFocus = remember { FocusRequester() }
    // The confirmation stays open only while Resign could act on it.
    val canResign = OnlineBoardView.of(state, promoting?.from)?.resignLive == true
    LaunchedEffect(canResign) { if (!canResign) confirming = false }
    // Back cancels the promotion choice, as Cancel does, and closes the confirmation, as Keep
    // playing does, before it leaves the board.
    BackHandler(enabled = promoting != null) { promotion = emptyList() }
    BackHandler(enabled = confirming) { confirming = false }
    // Closing More with Done or Back returns focus to More (local-game#C33).
    LaunchedEffect(moreClosed) { if (moreClosed > 0) moreFocus.requestFocus() }
    val confirmOpen = confirming && canResign
    val view = OnlineBoardView.of(state, promoting?.from, confirmOpen) ?: return
    val above = aboveText(view.above, seat)
    val prompt = promptText(view, above)
    val focus = remember { FocusRequester() }
    // A new prompt is announced as it arrives, and focus moves to its headline.
    val promptKey = view.above.takeIf { prompt != null }
    LaunchedEffect(promptKey) { if (promptKey != null) focus.requestFocus() }
    val targets = remember { CubeTargets() }
    var cubeDragging by remember { mutableStateOf(false) }
    val cube = view.cube
    val controls = cubeControls(view, targets, actions)
    val hint = cubeHint(view, seat, controls)
    val label = cubeLabel(cube, seat)
    val travel = rememberCubeTravel(cube)
    val cubeOn: (Side?) -> Boolean = { side ->
        if (side == null) cube.place == CubePlace.Centre else cube.place.strip == side
    }
    val cubeControl: @Composable (Dp) -> Unit = { size ->
        CubeControl(
            cube,
            size,
            label,
            hint,
            controls,
            Modifier.testTag("cube"),
            hidden = travel.hiding(cube.place),
            onDragging = { cubeDragging = it },
            onDrawnAt = { travel.drawn(cube.place, it) },
            onLetGo = travel::letGo
        )
    }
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
    val moves = game.legalMoves.filter { it.from == selection }
    val advantage = position.materialAdvantage()
    val opponent = seat.opponent
    val opponentName = game.names.of(opponent)
        ?.let { stringResource(R.string.online_opponent_identity, it, sideName(opponent)) }
        ?: sideName(opponent)
    val you = stringResource(R.string.online_you)
    val youSpoken = stringResource(R.string.online_you_spoken, sideName(seat))
    val strip: @Composable (Side, Boolean, Modifier) -> Unit = { side, twoLines, stripModifier ->
        val yours = side == seat
        GameStrip(
            side = side,
            name = if (yours) you else opponentName,
            captures = game.captures,
            advantage = advantage,
            tag = (if (yours) view.yourTag else view.opponentTag)?.let { tagText(it) },
            cube = cubeControl.takeIf { cubeOn(side) },
            modifier = stripModifier.zIndex(if (cubeDragging && cubeOn(side)) 1f else 0f),
            nameSpoken = if (yours) youSpoken else opponentName,
            longName = !yours,
            twoLines = twoLines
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
                position = position,
                bottomSide = seat,
                selection = selection,
                destinations = moves.map { it.to }.toSet(),
                enabled = view.canMove,
                onSquareTapped = { square ->
                    val chosen = moves.filter { it.to == square }
                    if (chosen.isNotEmpty()) {
                        selection = null
                        if (chosen.any { it.promotion != null }) {
                            promotion = chosen.filter { it.promotion != null }
                        } else {
                            actions.onMove(chosen.first())
                        }
                    } else {
                        selection = square.takeIf { from ->
                            game.legalMoves.any { it.from == from }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                check = view.check,
                locked = view.locked,
                summary = boardSummary(seat, above.headline.spoken.removeSuffix("."), position),
                unconfirmed = view.unconfirmed
            )
            if (cubeOn(null)) {
                Box(Modifier.align(Alignment.Center)) {
                    cubeControl(CuteTheme.sizes.cubeCentre)
                }
            }
            if (promoting != null) {
                PromotionChoice(promoting.to, seat, seat) { type ->
                    val move = promotion.firstOrNull { it.promotion == type }
                    promotion = emptyList()
                    move?.let(actions.onMove)
                }
            }
        }
    }
    val onCancelPromotion = { promotion = emptyList() }
    val onResign = { confirming = true }
    val onMore = { moreOpen = true }
    val spacing = CuteTheme.spacing
    BoxWithConstraints(modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
        val viewport = maxHeight
        // The largest-text layout (two-line strips, full-width actions) starts where
        // pass-and-play's three game actions no longer fit one row, so both modes switch at the
        // same text size: Resign and More alone would still fit at 200%.
        val columns = actionsNeedColumn(
            listOf(R.string.agree_draw, R.string.resign, R.string.more).map { stringResource(it) },
            maxWidth
        )
        StackWhenTight(
            viewport,
            columns,
            bands = listOf({ TallestOf(aboveTemplates()) {} }, { BandBelowTemplate() })
        ) { stacked ->
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                val topStrip = Modifier
                    .padding(bottom = spacing.space1)
                    .onPlaced { targets.top = it }
                val bottomStrip = Modifier
                    .padding(top = spacing.space1)
                    .onPlaced { targets.bottom = it }
                if (stacked) {
                    // The band above sits below the actions row, and is still read first.
                    Column(
                        Modifier
                            .onPlaced { travel.content = it }
                            .semantics { isTraversalGroup = true }
                    ) {
                        strip(opponent, columns, topStrip)
                        frame()
                        strip(seat, columns, bottomStrip)
                        ActionsRow(
                            view,
                            columns,
                            onResign,
                            onMore,
                            moreFocus,
                            Modifier.padding(
                                start = spacing.space3,
                                end = spacing.space3,
                                top = spacing.space2
                            )
                        )
                        BandAboveContent(
                            above,
                            Modifier.semantics {
                                isTraversalGroup = true
                                traversalIndex = -1f
                            },
                            heading = heading,
                            stacked = true
                        )
                        AnswerRow(
                            view,
                            columns,
                            actions,
                            onCancelPromotion,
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
                        TallestOf(aboveTemplates()) { BandAboveContent(above, heading = heading) }
                        strip(opponent, false, topStrip)
                        frame()
                        strip(seat, false, bottomStrip)
                        BandBelow(view, actions, onCancelPromotion, onResign, onMore, moreFocus)
                    }
                }
                travel.InTransit()
                if (confirmOpen) {
                    ConfirmPanel(
                        resignText(seat, game.stake),
                        onConfirm = {
                            confirming = false
                            actions.onResign()
                        },
                        onCancel = { confirming = false },
                        Modifier
                            .offset {
                                IntOffset(0, frameTop + CONFIRM_BELOW_FRAME_TOP.roundToPx())
                            }
                            .padding(horizontal = spacing.space6)
                    )
                }
            }
        }
    }
    if (moreOpen) {
        OnlineMoreSheet(
            onDone = {
                moreOpen = false
                moreClosed++
            }
        )
    }
}

/** The resign confirmation (`confirmResign`) for [seat] at [stake]. */
@Composable
private fun resignText(seat: Side, stake: Int) = ConfirmText(
    stringResource(R.string.resign),
    stringResource(R.string.confirm_resign, sideName(seat)),
    stringResource(R.string.confirm_resign_consequence, sideName(seat.opponent), points(stake)),
    stringResource(R.string.resign)
)

/** The band above the board as shown, and as a screen reader reads it. */
private class AboveText(
    val eyebrow: String?,
    val headline: Spoken,
    val captions: List<String>,
    val reason: Spoken?
) {
    /**
     * Eyebrow, headline, captions and reason line, as one phrase, each ending in a full stop
     * unless it ends in an ellipsis.
     */
    val spoken: String get() = (
        listOfNotNull(eyebrow, headline.spoken) + captions +
            listOfNotNull(reason?.spoken)
        )
        .map { it.removeSuffix(".") }
        .joinToString(" ") { if (it.endsWith("…")) it else "$it." }
}

/**
 * What's happening (design: GameScreen, above): an eyebrow, the headline in `status`, its
 * captions and reason line, bottom-aligned 8 above the opponent's strip. The [heading] modifier
 * goes on all of it, which screen readers read as one heading, announced as it changes.
 * [stacked] below the actions row (local-game#C35), it starts at the top at its own height.
 */
@Composable
private fun BandAboveContent(
    text: AboveText,
    modifier: Modifier = Modifier,
    heading: Modifier = Modifier,
    stacked: Boolean = false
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
            text.eyebrow?.let { CapsLabel(it) }
            Column {
                Text(text.headline.shown, style = CuteTheme.type.status, color = colors.ink)
                text.captions.forEach {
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
    }
}

/**
 * The tallest things the band above ever holds, at this width and text size: a turn in check
 * after a take, the offerer waiting, an automatic double before and after answering, the
 * longest results, each prompt and result with a rejected action said under it, and the
 * connection and action headlines.
 */
@Composable
private fun aboveTemplates(): List<@Composable () -> Unit> {
    val templates = listOf(
        OnlineAbove(
            headline = OnlineHeadline.ToMove(Side.Black),
            lines = listOf(
                OnlineLine.Check,
                OnlineLine.Took(Side.Black, 64),
                OnlineLine.BothContinued
            )
        ),
        OnlineAbove(
            headline = OnlineHeadline.Doubles(Side.Black, 64),
            lines = listOf(OnlineLine.Rejected)
        ),
        OnlineAbove(
            headline = OnlineHeadline.WaitingFor(Side.Black),
            lines = listOf(OnlineLine.YouDoubled(64))
        ),
        OnlineAbove(
            OnlineEyebrow.ChoiceIsPrivate,
            OnlineHeadline.AutomaticDouble,
            listOf(OnlineLine.Rejected, OnlineLine.OnlyOneWins(32))
        ),
        OnlineAbove(
            OnlineEyebrow.ChoiceIsPrivate,
            OnlineHeadline.WaitingFor(Side.Black),
            listOf(
                OnlineLine.YouChose(AutomaticAnswer.Continue),
                OnlineLine.OnlyOneWins(32)
            )
        ),
        OnlineAbove(
            OnlineEyebrow.GameOver,
            OnlineHeadline.Wins(Side.Black, 32),
            listOf(OnlineLine.Rejected, OnlineLine.Reason(EndReason.OpponentStopped, byYou = true))
        ),
        OnlineAbove(
            OnlineEyebrow.GameOver,
            OnlineHeadline.Draw(32),
            listOf(OnlineLine.Rejected, OnlineLine.Reason(EndReason.BothStopped, byYou = false))
        ),
        OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Disconnected),
        OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Checking),
        OnlineAbove(headline = OnlineHeadline.CheckingAction),
        OnlineAbove(headline = OnlineHeadline.Rejected)
    )
    val texts = templates.map { aboveText(it, Side.White) }
    return texts.map { text -> { BandAboveContent(text) } }
}

@Composable
private fun aboveText(above: OnlineAbove, seat: Side): AboveText {
    val opponent = sideName(seat.opponent)
    val captions = mutableListOf<String>()
    var reason: Spoken? = null
    above.lines.forEach { line ->
        when (line) {
            OnlineLine.Check -> captions += stringResource(R.string.check)
            OnlineLine.Rejected -> captions += stringResource(R.string.online_action_rejected)
            is OnlineLine.YouDoubled ->
                captions += stringResource(R.string.online_you_doubled, line.stake)
            is OnlineLine.YouTook ->
                captions +=
                    stringResource(R.string.online_you_took, line.stake)
            is OnlineLine.Took ->
                captions += stringResource(R.string.took, sideName(line.side), line.stake)
            OnlineLine.BothContinued -> captions += stringResource(R.string.online_both_continued)
            is OnlineLine.YouChose ->
                captions += stringResource(R.string.online_you_chose, choiceName(line.answer))
            is OnlineLine.OnlyOneWins ->
                reason = plain(stringResource(R.string.automatic_only_one, points(line.stake)))
            is OnlineLine.Reason -> reason = plain(reasonText(line, opponent))
        }
    }
    return AboveText(
        eyebrow = when (above.eyebrow) {
            OnlineEyebrow.LastConfirmed -> stringResource(R.string.online_last_confirmed)
            OnlineEyebrow.ChoiceIsPrivate -> stringResource(R.string.online_choice_private)
            OnlineEyebrow.GameOver -> stringResource(R.string.game_over)
            null -> null
        },
        headline = onlineHeadlineText(above.headline),
        captions = captions,
        reason = reason
    )
}

/** The band above's headline, as shown and as read (online-game, Interface text). */
@Composable
internal fun onlineHeadlineText(headline: OnlineHeadline): Spoken = when (headline) {
    OnlineHeadline.YourMove -> plain(stringResource(R.string.your_move))
    is OnlineHeadline.ToMove -> plain(stringResource(R.string.turn, sideName(headline.side)))
    is OnlineHeadline.Doubles ->
        plain(stringResource(R.string.doubled, sideName(headline.offerer), headline.stake))
    is OnlineHeadline.WaitingFor ->
        plain(stringResource(R.string.online_waiting_for, sideName(headline.side)))
    OnlineHeadline.AutomaticDouble -> plain(stringResource(R.string.automatic_title))
    is OnlineHeadline.YouWin -> plain(
        stringResource(R.string.online_you_win, points(headline.stake))
    )
    is OnlineHeadline.Wins ->
        plain(stringResource(R.string.win_points, sideName(headline.side), points(headline.stake)))
    is OnlineHeadline.Draw -> {
        val each = pointsTotal(headline.stake)
        Spoken(
            stringResource(R.string.draw_each, each.shown),
            stringResource(R.string.draw_each, each.spoken)
        )
    }
    OnlineHeadline.Checking -> plain(stringResource(R.string.online_checking))
    OnlineHeadline.CheckingAction -> plain(stringResource(R.string.online_action_checking))
    OnlineHeadline.Disconnected -> plain(stringResource(R.string.online_disconnected))
    OnlineHeadline.Rejected -> plain(stringResource(R.string.online_action_rejected))
    OnlineHeadline.PromotePawn -> plain(stringResource(R.string.promotion))
}

/** The reason line on the finished board, naming the [opponent] by colour and you as you. */
@Composable
private fun reasonText(line: OnlineLine.Reason, opponent: String): String = when (line.reason) {
    EndReason.Checkmate -> stringResource(R.string.ended_checkmate)
    EndReason.Stalemate -> stringResource(R.string.ended_stalemate)
    EndReason.InsufficientMaterial -> stringResource(R.string.ended_insufficient_material)
    EndReason.Agreement -> stringResource(R.string.ended_agreed)
    EndReason.Resignation -> if (line.byYou) {
        stringResource(R.string.online_you_resigned)
    } else {
        stringResource(R.string.ended_resigned, opponent)
    }
    EndReason.DoubleDeclined -> if (line.byYou) {
        stringResource(R.string.online_you_declined)
    } else {
        stringResource(R.string.online_declined_yours, opponent)
    }
    EndReason.OpponentStopped -> if (line.byYou) {
        stringResource(R.string.online_you_stopped, opponent)
    } else {
        stringResource(R.string.online_you_continued, opponent)
    }
    EndReason.BothStopped -> stringResource(R.string.ended_both_stopped)
}

@Composable
private fun choiceName(answer: AutomaticAnswer) = stringResource(
    when (answer) {
        AutomaticAnswer.Continue -> R.string.automatic_continue
        AutomaticAnswer.Stop -> R.string.automatic_stop
    }
)

@Composable
private fun tagText(tag: StripTag) = stringResource(
    when (tag) {
        StripTag.YourMove -> R.string.your_move
        StripTag.ToMove -> R.string.to_move
        StripTag.NotConfirmed -> R.string.online_not_confirmed
        StripTag.Paused -> R.string.online_paused
    }
)

/**
 * The prompt a decision that comes to you announces once as it arrives (`prompt`): the band
 * above, then each answer with its consequence; null while nothing waits for you.
 */
@Composable
private fun promptText(view: OnlineBoardView, above: AboveText): String? {
    val band = above.spoken.removeSuffix(".")
    return when (val answers = view.answers) {
        is OnlineAnswers.Double -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.take),
            lowerFirst(stringResource(R.string.play_for, points(answers.stake * 2))),
            stringResource(R.string.decline),
            lowerFirst(stringResource(R.string.online_lose, points(answers.stake)))
        )
        is OnlineAnswers.Automatic -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.automatic_continue),
            lowerFirst(
                stringResource(R.string.automatic_continue_effect, points(answers.proposed))
            ),
            stringResource(R.string.automatic_stop),
            lowerFirst(
                stringResource(R.string.automatic_stop_effect, pointsTotal(answers.stake).spoken)
            )
        )
        else -> null
    }
}

/**
 * What you can do (design: GameScreen, below, online): the actions row, Resign and More, 8
 * under your strip, and below it the answer row, bottom-aligned, as tall as the tallest thing
 * it ever holds. The rows never overlap, so nothing that comes to you appears where a game
 * action is (online-game#C36).
 */
@Composable
private fun BandBelow(
    view: OnlineBoardView,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit,
    onResign: () -> Unit,
    onMore: () -> Unit,
    moreFocus: FocusRequester
) {
    BandBelowLayout(
        actionsRow = { ActionsRow(view, false, onResign, onMore, moreFocus) },
        answers = { AnswerRow(view, false, actions, onCancelPromotion) }
    )
}

/** The band below as tall as it ever is, measured to decide the stacked layout. */
@Composable
private fun BandBelowTemplate() = BandBelowLayout(
    actionsRow = {
        ButtonGroup(
            false,
            listOf(
                { modifier -> ActionButton(stringResource(R.string.resign), {}, modifier) },
                { modifier -> ActionButton(stringResource(R.string.more), {}, modifier) }
            )
        )
    },
    answers = {}
)

@Composable
private fun BandBelowLayout(actionsRow: @Composable () -> Unit, answers: @Composable () -> Unit) {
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
            OnlineAnswers.Double(32),
            OnlineAnswers.Automatic(32, 64),
            OnlineAnswers.Retry,
            OnlineAnswers.CancelPromotion(Square.of("a7")),
            OnlineAnswers.NextSteps
        ).map { template ->
            { ButtonGroup(false, answerButtons(template, true, OnlineActions(), {})) }
        }
        TallestOf(templates, Modifier.testTag("answers")) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) { answers() }
        }
    }
}

/**
 * The actions row (online-game#C36): Resign, live only on your turn while nothing waits and
 * otherwise paused in place, and More, always live; as [columns] of full-width buttons at the
 * largest text sizes. Resign becomes a new control whenever it changes, so a touch already on
 * it can't act on it (local-game#C32). More takes focus back, where it is, when the sheet
 * closes.
 */
@Composable
private fun ActionsRow(
    view: OnlineBoardView,
    columns: Boolean,
    onResign: () -> Unit,
    onMore: () -> Unit,
    moreFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    val minHeight = if (columns) CuteTheme.sizes.buttonH else CuteTheme.sizes.tapMin
    ButtonGroup(
        columns,
        listOf(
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
            { buttonModifier ->
                ActionButton(
                    stringResource(R.string.more),
                    onMore,
                    buttonModifier.focusRequester(moreFocus).focusInPlace(),
                    minHeight = minHeight
                )
            }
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
    modifier: Modifier = Modifier
) {
    val answers = view.answers ?: return
    key(answers, view.answersLive) {
        ButtonGroup(
            columns,
            answerButtons(answers, view.answersLive, actions, onCancelPromotion),
            modifier
        )
    }
}

/**
 * The buttons for [answers]: Take and Decline, Continue and Stop, each with its consequence;
 * Retry; Cancel during promotion; or Join another game and Home on the finished board.
 */
private fun answerButtons(
    answers: OnlineAnswers,
    live: Boolean,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit
): List<@Composable (Modifier) -> Unit> = when (answers) {
    is OnlineAnswers.Double -> listOf(
        { modifier ->
            AnswerButton(
                stringResource(R.string.take),
                stringResource(R.string.play_for, points(answers.stake * 2)),
                { actions.onAnswerDouble(true) },
                modifier,
                live
            )
        },
        { modifier ->
            AnswerButton(
                stringResource(R.string.decline),
                stringResource(R.string.online_lose, points(answers.stake)),
                { actions.onAnswerDouble(false) },
                modifier,
                live
            )
        }
    )
    is OnlineAnswers.Automatic -> listOf(
        { modifier ->
            AnswerButton(
                stringResource(R.string.automatic_continue),
                stringResource(R.string.automatic_continue_effect, points(answers.proposed)),
                { actions.onAnswerAutomatic(true) },
                modifier,
                live
            )
        },
        { modifier ->
            AnswerButton(
                stringResource(R.string.automatic_stop),
                stringResource(R.string.automatic_stop_effect, pointsTotal(answers.stake).shown),
                { actions.onAnswerAutomatic(false) },
                modifier,
                live
            )
        }
    )
    OnlineAnswers.Retry -> listOf { modifier ->
        NextStepButton(stringResource(R.string.retry), actions.onRetry, modifier)
    }
    is OnlineAnswers.CancelPromotion -> listOf { modifier ->
        ActionButton(
            stringResource(R.string.promotion_cancel, answers.square.name),
            onCancelPromotion,
            modifier
        )
    }
    OnlineAnswers.NextSteps -> listOf(
        { modifier ->
            NextStepButton(
                stringResource(R.string.online_join_another),
                actions.onJoinAnother,
                modifier,
                live
            )
        },
        { modifier -> ActionButton(stringResource(R.string.home), actions.onHome, modifier) }
    )
}

/**
 * What the cube does now (local-game, The cube as the control, from this phone's point of
 * view): offer while it is live on your move, take or decline while you answer an offer in the
 * centre, and nothing otherwise. Your strip is the bottom one, the offerer's the top one.
 */
@Composable
private fun cubeControls(
    view: OnlineBoardView,
    targets: CubeTargets,
    actions: OnlineActions
): CubeControls? {
    val margin = with(LocalDensity.current) { CUBE_DROP_MARGIN.toPx() }
    return when {
        view.cubeAnswers -> {
            val take = stringResource(R.string.take)
            val decline = stringResource(R.string.decline)
            val onTake = { actions.onAnswerDouble(true) }
            val onDecline = { actions.onAnswerDouble(false) }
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
        view.cube.state == CubeState.Live -> {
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

/** The cube's hint while it is live on your move, or while you answer the opponent's offer. */
@Composable
private fun cubeHint(view: OnlineBoardView, seat: Side, controls: CubeControls?): String? = when {
    controls == null -> null
    view.cubeAnswers -> stringResource(R.string.cube_answer_hint, sideName(seat.opponent))
    else -> stringResource(R.string.cube_hint, view.cube.stake * 2)
}

/**
 * The cube's label by its place (`cube`), with “your side” for your strip and the opponent by
 * colour.
 */
@Composable
private fun cubeLabel(cube: CubeView, seat: Side): String {
    val automatic = cube.state == CubeState.Automatic
    return when (val place = cube.place) {
        is CubePlace.Free -> stringResource(
            if (automatic) R.string.cube_free_automatic else R.string.cube_free,
            cube.stake
        )
        is CubePlace.Owned -> when {
            place.side == seat -> stringResource(
                if (automatic) R.string.online_cube_yours_automatic else R.string.online_cube_yours,
                cube.stake
            )
            else -> stringResource(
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
            seat -> stringResource(R.string.online_cube_final_yours, cube.stake)
            else -> stringResource(R.string.cube_final, cube.stake, sideName(place.winner))
        }
    }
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
            OnlineActions()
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
            OnlineActions()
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
                    state = Snapshot.State.Finished,
                    stake = 4,
                    result = GameResult(Side.Black, EndReason.DoubleDeclined)
                ),
                seat = Side.Black,
                connection = Connection.Current
            ),
            OnlineActions()
        )
    }
}

private fun previewGame() = Snapshot(
    id = "preview",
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
