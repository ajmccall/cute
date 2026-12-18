package md.alasdair.cute.onlinegame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import md.alasdair.cute.localgame.CUBE_DROP_MARGIN
import md.alasdair.cute.localgame.ChessBoard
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
import md.alasdair.cute.ui.theme.CuteTheme

/** What the online board's controls do; the screen decides when each is live. */
class OnlineActions(
    val onMove: (Move) -> Unit = {},
    val onOfferDouble: () -> Unit = {},
    val onAnswerDouble: (take: Boolean) -> Unit = {},
    val onAnswerAutomatic: (continuePlay: Boolean) -> Unit = {},
    val onResign: () -> Unit = {},
    val onMore: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onJoinAnother: () -> Unit = {},
    val onHome: () -> Unit = {}
)

/**
 * The online board (design: GameScreen, online; online-game, Screens and surfaces) from this
 * phone's point of view: the band above, the opponent's strip, the board in its frame, your
 * strip, and the band below with the actions row, Resign and More, over the answer row, where
 * everything that comes to you appears. Each band is as tall as the tallest thing it ever
 * holds, so the board keeps its place in every state. The cube is the doubling control. A move
 * is only an intent: the board shows the confirmed position until the service confirms it.
 */
@Composable
fun OnlineBoardScreen(
    state: OnlineGameState,
    actions: OnlineActions,
    modifier: Modifier = Modifier
) {
    val game = state.game ?: return
    val seat = state.seat ?: return
    val position = game.position ?: return
    val current = state.connection == Connection.Current
    var selection by remember(game.id, game.revision, current) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, current) {
        mutableStateOf<List<Move>>(emptyList())
    }
    val promoting = promotion.firstOrNull()
    // Back cancels the promotion choice, as Cancel does, before it leaves the board.
    BackHandler(enabled = promoting != null) { promotion = emptyList() }
    val view = OnlineBoardView.of(state, promoting?.from) ?: return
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
    val moves = game.legalMoves.filter { it.from == selection }
    val advantage = position.materialAdvantage()
    val opponent = seat.opponent
    val opponentName = game.names.of(opponent)
        ?.let { stringResource(R.string.online_opponent_identity, it, sideName(opponent)) }
        ?: sideName(opponent)
    BoxWithConstraints(modifier.fillMaxSize().background(CuteTheme.colors.paper)) {
        val viewport = maxHeight
        Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            GameColumn(viewport, Modifier.onPlaced { travel.content = it }) {
                BandAbove(above, spoken = prompt ?: above.spoken, focus = focus)
                GameStrip(
                    side = opponent,
                    name = opponentName,
                    captures = game.captures,
                    advantage = advantage,
                    tag = view.opponentTag?.let { tagText(it) },
                    cube = cubeControl.takeIf { cubeOn(opponent) },
                    modifier = Modifier
                        .zIndex(if (cubeDragging && cubeOn(opponent)) 1f else 0f)
                        .padding(bottom = CuteTheme.spacing.space1)
                        .onPlaced { targets.top = it },
                    longName = true
                )
                BoardFrame(
                    Modifier
                        .zIndex(if (cubeDragging && cubeOn(null)) 1f else 0f)
                        .onPlaced { targets.frame = it }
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
                        summary = boardSummary(seat, above.headline.spoken, position)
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
                GameStrip(
                    side = seat,
                    name = stringResource(R.string.online_you),
                    nameSpoken = stringResource(R.string.online_you_spoken, sideName(seat)),
                    captures = game.captures,
                    advantage = advantage,
                    tag = view.yourTag?.let { tagText(it) },
                    cube = cubeControl.takeIf { cubeOn(seat) },
                    modifier = Modifier
                        .zIndex(if (cubeDragging && cubeOn(seat)) 1f else 0f)
                        .padding(top = CuteTheme.spacing.space1)
                        .onPlaced { targets.bottom = it }
                )
                BandBelow(view, actions, onCancelPromotion = { promotion = emptyList() })
            }
            travel.InTransit()
        }
    }
}

/** The band above the board as shown, and as a screen reader reads it. */
private class AboveText(
    val eyebrow: String?,
    val headline: Spoken,
    val captions: List<String>,
    val reason: Spoken?
) {
    /** Eyebrow, headline, captions and reason line, as one phrase. */
    val spoken: String get() = (
        listOfNotNull(eyebrow, headline.spoken.removeSuffix(".")) +
            captions + listOfNotNull(reason?.spoken?.removeSuffix("."))
        ).joinToString(". ", postfix = ".")
}

/**
 * What's happening (design: GameScreen, above): an eyebrow, the headline in `status`, its
 * captions and reason line, bottom-aligned 8 above the opponent's strip and as tall as the
 * tallest state it holds. Screen readers read it as one heading, announced as it changes.
 */
@Composable
private fun BandAbove(text: AboveText, spoken: String, focus: FocusRequester) {
    TallestOf(templates = aboveTemplates()) {
        BandAboveContent(
            text,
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
private fun BandAboveContent(text: AboveText, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    Column(
        Modifier.fillMaxSize().padding(
            start = CuteTheme.spacing.space3,
            end = CuteTheme.spacing.space3,
            bottom = CuteTheme.spacing.space2
        ),
        verticalArrangement = Arrangement.Bottom
    ) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
 * after a take, the offerer waiting, an answered automatic double, the longest result, and the
 * longest connection headline under its eyebrow.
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
            headline = OnlineHeadline.WaitingFor(Side.Black),
            lines = listOf(OnlineLine.YouDoubled(64))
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
            listOf(OnlineLine.Reason(EndReason.OpponentStopped, byYou = true))
        ),
        OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Disconnected)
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
        headline = headlineText(above.headline),
        captions = captions,
        reason = reason
    )
}

@Composable
private fun headlineText(headline: OnlineHeadline): Spoken = when (headline) {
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
    onCancelPromotion: () -> Unit
) {
    val row = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    Column(
        Modifier.fillMaxWidth().padding(
            start = CuteTheme.spacing.space3,
            end = CuteTheme.spacing.space3,
            top = CuteTheme.spacing.space2,
            bottom = CuteTheme.spacing.space2
        ),
        verticalArrangement = gap
    ) {
        Row(row.testTag("actions"), horizontalArrangement = gap) {
            ActionButton(
                stringResource(R.string.resign),
                actions.onResign,
                Modifier.weight(1f).fillMaxHeight(),
                enabled = view.resignLive
            )
            ActionButton(
                stringResource(R.string.more),
                actions.onMore,
                Modifier.weight(1f).fillMaxHeight()
            )
        }
        val templates: List<@Composable () -> Unit> = listOf(
            OnlineAnswers.Double(32),
            OnlineAnswers.Automatic(32, 64),
            OnlineAnswers.Retry,
            OnlineAnswers.CancelPromotion(Square.of("a7")),
            OnlineAnswers.NextSteps
        ).map { template -> { AnswerRow(template, true, OnlineActions(), {}) } }
        TallestOf(templates, Modifier.testTag("answers")) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
                view.answers?.let { AnswerRow(it, view.answersLive, actions, onCancelPromotion) }
            }
        }
    }
}

@Composable
private fun AnswerRow(
    answers: OnlineAnswers,
    live: Boolean,
    actions: OnlineActions,
    onCancelPromotion: () -> Unit
) {
    val row = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
    val gap = Arrangement.spacedBy(CuteTheme.spacing.space2)
    val cell = Modifier.fillMaxHeight()
    when (answers) {
        is OnlineAnswers.Double -> Row(row, horizontalArrangement = gap) {
            AnswerButton(
                stringResource(R.string.take),
                stringResource(R.string.play_for, points(answers.stake * 2)),
                { actions.onAnswerDouble(true) },
                cell.weight(1f),
                live
            )
            AnswerButton(
                stringResource(R.string.decline),
                stringResource(R.string.online_lose, points(answers.stake)),
                { actions.onAnswerDouble(false) },
                cell.weight(1f),
                live
            )
        }
        is OnlineAnswers.Automatic -> Row(row, horizontalArrangement = gap) {
            AnswerButton(
                stringResource(R.string.automatic_continue),
                stringResource(R.string.automatic_continue_effect, points(answers.proposed)),
                { actions.onAnswerAutomatic(true) },
                cell.weight(1f),
                live
            )
            AnswerButton(
                stringResource(R.string.automatic_stop),
                stringResource(R.string.automatic_stop_effect, pointsTotal(answers.stake).shown),
                { actions.onAnswerAutomatic(false) },
                cell.weight(1f),
                live
            )
        }
        OnlineAnswers.Retry ->
            NextStepButton(stringResource(R.string.retry), actions.onRetry, Modifier.fillMaxWidth())
        is OnlineAnswers.CancelPromotion -> ActionButton(
            stringResource(R.string.promotion_cancel, answers.square.name),
            onCancelPromotion,
            Modifier.fillMaxWidth()
        )
        OnlineAnswers.NextSteps -> Row(row, horizontalArrangement = gap) {
            NextStepButton(
                stringResource(R.string.online_join_another),
                actions.onJoinAnother,
                cell.weight(1f),
                live
            )
            ActionButton(stringResource(R.string.home), actions.onHome, cell.weight(1f))
        }
    }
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
