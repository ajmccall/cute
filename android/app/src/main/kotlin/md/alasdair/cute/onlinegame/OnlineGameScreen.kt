package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import md.alasdair.cute.R
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.pointsTotal
import md.alasdair.cute.localgame.rightToOffer

/** The online board is refreshed only while this destination is foreground-visible. */
@Composable
fun OnlineGameScreen(
    viewModel: OnlineGameViewModel,
    onCancel: () -> Unit = {},
    onJoinNew: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshWhileVisible() }
    }
    val game = state.game
    val seat = state.seat
    val current = state.connection == Connection.Current
    val canResign = game?.state == Snapshot.State.Playing && game.position?.sideToMove == seat
    val canLeave = game?.canLeaveMatch == true
    val drawDeclined = game != null &&
        seat != null &&
        game.state == Snapshot.State.Playing &&
        game.position?.sideToMove == seat &&
        !game.offerDrawAvailable
    var confirmation by remember(game?.id, current, canResign, canLeave) {
        mutableStateOf<OnlineConfirmation?>(null)
    }
    var queueCandidate by remember(game?.id, game?.state, game?.revision) {
        mutableStateOf<Move?>(null)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        if (state.actionRejected) Text(stringResource(R.string.online_action_rejected))
        if (state.queueMoveTooLate) {
            Text(
                stringResource(R.string.online_queue_move_too_late),
                Modifier.testTag("drawNotice").semantics {
                    liveRegion = LiveRegionMode.Polite
                }
            )
        } else if (drawDeclined) {
            Text(
                stringResource(R.string.online_draw_declined),
                Modifier.testTag("drawNotice").semantics {
                    liveRegion = LiveRegionMode.Polite
                }
            )
        }
        when (state.connection) {
            Connection.Checking -> {
                Text(stringResource(R.string.online_checking))
                if (state.game?.position != null && state.seat != null) {
                    Text(stringResource(R.string.online_last_confirmed))
                }
            }
            Connection.ActionPending -> {
                Text(stringResource(R.string.online_action_checking))
                if (state.game?.position != null && state.seat != null) {
                    Text(stringResource(R.string.online_last_confirmed))
                }
            }
            Connection.Disconnected -> {
                Text(stringResource(R.string.online_disconnected))
                if (state.game != null) Text(stringResource(R.string.online_last_confirmed))
                Button(onClick = viewModel::retry) { Text(stringResource(R.string.retry)) }
            }
            Connection.Removed, Connection.Expired, Connection.Cancelled -> {
                Text(
                    stringResource(
                        when (state.connection) {
                            Connection.Expired -> R.string.online_expired
                            Connection.Cancelled -> R.string.online_cancelled
                            else -> R.string.online_game_removed
                        }
                    )
                )
                Button(onClick = onJoinNew) { Text(stringResource(R.string.online_join_game)) }
            }
            Connection.SignedOut -> Text(stringResource(R.string.online_signed_out))
            Connection.Current -> Unit
        }
        if (game?.state == Snapshot.State.Waiting) {
            if (seat != null) {
                game.names.of(seat)?.let { ownName ->
                    Text(
                        stringResource(
                            R.string.online_waiting_identity,
                            sideName(seat),
                            ownName
                        )
                    )
                }
            }
            Text(stringResource(R.string.online_waiting))
            if (state.connection == Connection.Current) {
                Button(onClick = onCancel) { Text(stringResource(R.string.online_cancel_waiting)) }
            }
        }
        val position = game?.position
        if (game != null && position != null && seat != null) {
            if (game.state != Snapshot.State.Waiting) {
                OnlinePlayerIdentity(game.names, seat)
                OnlineMatchScore(game.match, seat)
                game.match.result?.let { OnlineMatchResult(it, seat) }
                OnlinePlayerIdentity(game.names, seat.opponent)
            }
            OnlineBoard(game, seat, state.connection == Connection.Current) { move ->
                if (game.state == Snapshot.State.AwaitingDraw) {
                    queueCandidate = move
                } else {
                    viewModel.move(move)
                }
            }
            val sideToMove = position.sideToMove
            // A pending automatic decision shows the current stake in its own panel, and neither
            // seat may offer, so the board advertises neither a stake nor a right to offer.
            // A finished Game keeps its stake beside the result, but no seat may offer, so it
            // advertises no right to offer.
            if (game.state != Snapshot.State.AwaitingAutomatic) {
                Text(
                    stringResource(
                        R.string.stake,
                        pluralStringResource(R.plurals.points, game.stake, game.stake)
                    )
                )
                if (game.state in setOf(Snapshot.State.Playing, Snapshot.State.AwaitingDouble)) {
                    Text(rightToOffer(game.stake, game.nextDoubler))
                }
            }
            game.automaticOutcome?.let { AutomaticResolution(it) }
            game.pendingAutomatic?.takeIf { game.state == Snapshot.State.AwaitingAutomatic }
                ?.let { decision ->
                    AutomaticDecision(decision, current, viewModel::answerAutomatic)
                }
            game.pendingDraw?.takeIf { game.state == Snapshot.State.AwaitingDraw }
                ?.let { offer ->
                    DrawOfferSurface(
                        offer,
                        game,
                        seat,
                        current,
                        viewModel::acceptDraw,
                        viewModel::declineDraw
                    )
                }
            val offer = game.pendingDouble?.takeIf {
                game.state == Snapshot.State.AwaitingDouble
            }
            // The status above the board names the responder.
            if (offer != null) {
                val offerer = sideName(offer.offerer)
                Text(
                    stringResource(
                        R.string.take_effect,
                        pluralStringResource(
                            R.plurals.points,
                            game.stake * 2,
                            game.stake * 2
                        )
                    )
                )
                Text(
                    stringResource(
                        R.string.decline_effect,
                        offerer,
                        pluralStringResource(R.plurals.points, game.stake, game.stake)
                    )
                )
                if (seat == offer.responder) {
                    Button(onClick = {
                        viewModel.answerDouble(true)
                    }, enabled = current) { Text(stringResource(R.string.take)) }
                    Button(onClick = {
                        viewModel.answerDouble(false)
                    }, enabled = current) { Text(stringResource(R.string.decline)) }
                }
            }
            if (canResign) {
                Button(
                    onClick = { confirmation = OnlineConfirmation.ResignGame },
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_resign_game)) }
            }
            if (game.state == Snapshot.State.Playing &&
                sideToMove == seat &&
                game.offerDrawAvailable
            ) {
                OutlinedButton(
                    onClick = viewModel::offerDraw,
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_offer_draw)) }
            }
            if (game.state == Snapshot.State.Playing &&
                sideToMove == seat &&
                !game.atMaximumStake &&
                (game.nextDoubler == null || game.nextDoubler == seat)
            ) {
                Button(onClick = viewModel::offerDouble, enabled = current) {
                    Text(stringResource(R.string.offer_double))
                }
            }
            if (game.state == Snapshot.State.BetweenGames) {
                game.match.ready?.let {
                    OnlineMatchReadiness(it, game.names, seat, current, viewModel::nextGame)
                }
            }
            if (canLeave) {
                Button(
                    onClick = { confirmation = OnlineConfirmation.LeaveMatch },
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_leave_match)) }
            }
            if (game.state == Snapshot.State.MatchOver) {
                Button(
                    onClick = onJoinNew,
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_join_another_match)) }
            }
        }
    }
    if (confirmation != null && game != null) {
        val resigning = confirmation == OnlineConfirmation.ResignGame
        val title = if (resigning) {
            stringResource(
                R.string.online_confirm_resign_game,
                pluralStringResource(R.plurals.points, game.stake, game.stake)
            )
        } else {
            stringResource(R.string.online_confirm_leave_match)
        }
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(title) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmation = null
                        if (resigning) viewModel.resign() else viewModel.leaveMatch()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmation = null
                }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    val candidate = queueCandidate
    if (candidate != null && game != null) {
        AlertDialog(
            onDismissRequest = { queueCandidate = null },
            title = { Text(stringResource(R.string.online_confirm_queue_move)) },
            text = { Text(moveText(candidate)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        queueCandidate = null
                        viewModel.queueMove(candidate)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_queue_move)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { queueCandidate = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun DrawOfferSurface(
    offer: PendingDraw,
    game: Snapshot,
    seat: Side,
    current: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    val isOfferer = seat == offer.offerer
    val waiting = stringResource(R.string.online_draw_waiting)
    val offered = stringResource(R.string.online_draw_offered, sideName(offer.offerer))
    val half = pointsTotal(game.stake)
    val awardShown = stringResource(R.string.draw_award, half.shown)
    val awardSpoken = stringResource(R.string.draw_award, half.spoken)
    val queued = game.queuedMove?.takeIf {
        isOfferer && game.state == Snapshot.State.AwaitingDraw
    }
    val queuedText = queued?.let { stringResource(R.string.online_queued_move, moveText(it)) }
    val spoken = if (isOfferer) {
        listOfNotNull(waiting, queuedText).joinToString(" ")
    } else {
        "$offered $awardSpoken"
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                Modifier.testTag("drawOffer").semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = spoken
                }
            ) {
                if (isOfferer) {
                    Text(waiting, style = MaterialTheme.typography.titleMedium)
                    if (queuedText != null) Text(queuedText)
                } else {
                    Text(offered, style = MaterialTheme.typography.titleMedium)
                    Text(awardShown)
                }
            }
            if (!isOfferer) {
                OutlinedButton(
                    onClick = onAccept,
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_accept_draw)) }
                OutlinedButton(
                    onClick = onDecline,
                    enabled = current,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.online_decline_draw)) }
            }
        }
    }
}

@Composable
private fun moveText(move: Move): String {
    val from = move.from.name
    val to = move.to.name
    val promotion = move.promotion
    return if (promotion == null) {
        stringResource(R.string.move_to, from, to)
    } else {
        stringResource(R.string.move_to_promotion, from, to, pieceName(promotion))
    }
}

@Composable
private fun pieceName(type: PieceType): String = stringResource(
    when (type) {
        PieceType.Queen -> R.string.queen
        PieceType.Rook -> R.string.rook
        PieceType.Bishop -> R.string.bishop
        PieceType.Knight -> R.string.knight
        PieceType.Pawn -> R.string.white_pawn
        PieceType.King -> R.string.white_king
    }
)

private enum class OnlineConfirmation { ResignGame, LeaveMatch }

@Composable
private fun OnlineMatchReadiness(
    ready: MatchReadiness,
    names: SeatNames,
    seat: Side,
    current: Boolean,
    onNextGame: () -> Unit
) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        for (side in listOf(seat, seat.opponent)) {
            names.of(side)?.let { name ->
                val label = if (ready.of(side)) {
                    R.string.online_ready
                } else {
                    R.string.online_not_ready
                }
                Text(stringResource(label, name))
            }
        }
        if (ready.of(seat)) Text(stringResource(R.string.online_waiting_ready))
    }
    if (!ready.of(seat)) {
        Button(onNextGame, Modifier.heightIn(min = 48.dp), enabled = current) {
            Text(stringResource(R.string.online_next_game))
        }
    }
}

@Composable
private fun OnlineMatchResult(result: MatchResult, seat: Side) {
    val message = when {
        result.reason == MatchResult.Reason.Concession -> if (result.winner == seat) {
            R.string.online_won_by_concession
        } else {
            R.string.online_lost_by_concession
        }
        result.winner == null -> R.string.online_match_draw
        result.winner == seat -> R.string.online_match_win
        else -> R.string.online_match_loss
    }
    Text(
        stringResource(message),
        modifier = Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        }
    )
}

@Composable
private fun OnlinePlayerIdentity(names: SeatNames, seat: Side) {
    names.of(seat)?.let { name ->
        Text(stringResource(R.string.online_player_identity, name, sideName(seat)))
    }
}

@Composable
private fun sideName(side: Side) =
    stringResource(if (side == Side.White) R.string.side_white else R.string.side_black)

@Composable
private fun OnlineMatchScore(match: OnlineMatch, seat: Side) {
    val youAreWhite = seat == Side.White
    val yours = pointsTotal(if (youAreWhite) match.score.whiteHalves else match.score.blackHalves)
    val theirs = pointsTotal(if (youAreWhite) match.score.blackHalves else match.score.whiteHalves)
    val spoken =
        stringResource(R.string.online_match_score, yours.spoken, theirs.spoken, match.target)
    Text(
        stringResource(R.string.online_match_score, yours.shown, theirs.shown, match.target),
        modifier = Modifier.semantics { contentDescription = spoken }
    )
}
