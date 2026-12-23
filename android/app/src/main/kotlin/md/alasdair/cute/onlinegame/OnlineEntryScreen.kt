package md.alasdair.cute.onlinegame

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.R
import md.alasdair.cute.game.SideSwatch
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import md.alasdair.cute.ui.components.Banner
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.ButtonKind
import md.alasdair.cute.ui.components.CapsLabel
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.OutsideGameScreen
import md.alasdair.cute.ui.components.RuledBlock
import md.alasdair.cute.ui.theme.CuteTheme

@Composable
fun OnlineEntryRoute(
    onResume: () -> Unit,
    onChooseName: () -> Unit,
    viewModel: OnlineEntryViewModel = hiltViewModel(),
    onUp: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleStartEffect(viewModel) { onStopOrDispose { viewModel.screenLeft() } }
    // Not ON_START, which a back swipe over the next screen also sends, even if it is cancelled.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    LaunchedEffect(state) {
        when (val shown = state) {
            is OnlineEntryState.Joined -> {
                viewModel.gameOpened(shown.matchId)
                onResume()
            }
            is OnlineEntryState.ChoosingName -> if (shown.open) {
                viewModel.nameOpened()
                onChooseName()
            }
            else -> Unit
        }
    }
    OnlineEntryScreen(
        state = state,
        onSignIn = { viewModel.signIn(context) },
        onResume = {
            val shown = viewModel.uiState.value
            if (shown is OnlineEntryState.SignedIn && shown.pending != null) {
                viewModel.resume()
            } else {
                onResume()
            }
        },
        onRetry = viewModel::retry,
        onJoin = viewModel::matchmake,
        onSelectTarget = viewModel::selectTarget,
        onChangeName = {
            viewModel.nameOpened()
            onChooseName()
        },
        onSignOut = viewModel::signOut,
        onUp = onUp
    )
}

@Composable
fun OnlineNameRoute(onDone: () -> Unit, viewModel: OnlineNameViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.done, state.invalidated) {
        if (state.done || state.invalidated) onDone()
    }
    OnlineNameScreen(state, viewModel::updateName, viewModel::save, viewModel::retry)
}

/**
 * The Player's Online match, or Online play in its place when there is no match to show.
 * [gameViewModel] is the match's own view model.
 */
@Composable
fun OnlineGameRoute(
    onHome: () -> Unit,
    onChangeName: () -> Unit,
    onPlayAgain: () -> Unit = {},
    viewModel: OnlineGameSeatViewModel = hiltViewModel(),
    gameViewModel: @Composable (matchId: String) -> OnlineGameViewModel = { matchId ->
        hiltViewModel<OnlineGameViewModel, OnlineGameViewModel.Factory>(
            key = matchId,
            creationCallback = { factory -> factory.create(matchId) }
        )
    },
    onSignedOut: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    val matchId = (state as? OnlineEntryState.Ready)?.matchId
    if (matchId != null) {
        OnlineGameScreen(
            gameViewModel(matchId),
            onCancel = viewModel::cancelWaiting,
            onPlayAgain = onPlayAgain,
            onHome = onHome
        )
    } else {
        LaunchedEffect(state) {
            if (state is OnlineEntryState.SignedOut) onSignedOut()
        }
        OnlineEntryScreen(
            state = state,
            onSignIn = { viewModel.signIn(context) },
            onResume = viewModel::retry,
            onRetry = viewModel::retry,
            onJoin = viewModel::matchmake,
            onSelectTarget = viewModel::selectTarget,
            onChangeName = {
                // Leaving before Play discards the choice (C59).
                viewModel.selectTarget(OnlineTarget.default)
                onChangeName()
            },
            onSignOut = viewModel::signOut
        )
    }
}

/**
 * Online play (design: Screens outside a game). Its headline is the entry's name; what the
 * Player's status says is the body, and the next step is the button at the bottom. Signing in,
 * naming, Join, Joining and Resume all use this one screen.
 */
@Composable
fun OnlineEntryScreen(
    state: OnlineEntryState,
    onSignIn: () -> Unit = {},
    onResume: () -> Unit = {},
    onRetry: () -> Unit = {},
    onJoin: () -> Unit = {},
    onSelectTarget: (OnlineTarget) -> Unit = {},
    onChangeName: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onUp: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        val signIn = stringResource(R.string.online_sign_in)
        val retry = stringResource(R.string.retry)
        val resume = stringResource(R.string.online_resume)
        val play = stringResource(R.string.online_play_match)
        val joining = stringResource(R.string.online_join_checking)
        val shown: EntryShown = when (state) {
            OnlineEntryState.Checking -> EntryShown(R.string.online_checking)
            is OnlineEntryState.SignedOut -> EntryShown(
                when (state.reason) {
                    SignedOutReason.Invalidated -> R.string.online_signed_out
                    SignedOutReason.SignInFailed -> R.string.online_sign_in_failed
                    null -> null
                },
                primary = { CuteButton(signIn, onSignIn) }
            )
            OnlineEntryState.SigningIn -> EntryShown(
                primary = {
                    CuteButton(
                        signIn,
                        onSignIn,
                        paused = true,
                        status = stringResource(R.string.online_signing_in)
                    )
                }
            )
            OnlineEntryState.SignInUnreachable -> EntryShown(
                R.string.online_service_unreachable,
                primary = { CuteButton(retry, onRetry) }
            )
            is OnlineEntryState.ChoosingName -> if (!state.open) {
                EntryShown(primary = { CuteButton(signIn, onSignIn) })
            } else {
                EntryShown(R.string.online_checking)
            }
            OnlineEntryState.UnreadableSignIn -> EntryShown(
                R.string.online_sign_in_unreadable,
                primary = { CuteButton(retry, onRetry) }
            )
            is OnlineEntryState.Joined -> EntryShown(
                primary = { CuteButton(play, {}, paused = true, status = joining) }
            )
            is OnlineEntryState.Ready -> EntryShown(primary = { CuteButton(resume, onResume) })
            is OnlineEntryState.SignedIn ->
                signedIn(state, onResume, onRetry, onJoin, onSelectTarget)
        }
        OutsideGameScreen(
            headline = stringResource(R.string.online_play),
            buttons = { shown.primary?.invoke(this) }
        ) {
            shown.message?.let { BodyText(stringResource(it)) }
            shown.notice?.let { Banner(stringResource(it)) }
            shown.block?.invoke()
            if (state is OnlineEntryState.SignedIn) {
                CuteButton(
                    stringResource(R.string.online_change_name),
                    onChangeName,
                    kind = ButtonKind.Secondary
                )
                CuteButton(
                    stringResource(R.string.online_sign_out),
                    onSignOut,
                    kind = ButtonKind.Secondary
                )
            }
        }
    }
    if (onUp != null) {
        DestinationWithUp(onUp = onUp, content = content)
    } else {
        content()
    }
}

/**
 * What the entry shows for one status: a body [message], a [notice] for a request that may not
 * have arrived, a [block] about the Player's game, and the [primary] next step at the bottom.
 */
private class EntryShown(
    @StringRes val message: Int? = null,
    @StringRes val notice: Int? = null,
    val block: (@Composable () -> Unit)? = null,
    val primary: (@Composable ColumnScope.() -> Unit)? = null
)

private fun signedIn(
    state: OnlineEntryState.SignedIn,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onJoin: () -> Unit,
    onSelectTarget: (OnlineTarget) -> Unit
): EntryShown {
    val retry: @Composable ColumnScope.() -> Unit = {
        CuteButton(stringResource(R.string.retry), onRetry)
    }
    val choice: @Composable () -> Unit = {
        TargetChoice(state.target, onSelectTarget)
    }
    val play: @Composable ColumnScope.() -> Unit = {
        CuteButton(stringResource(R.string.online_play_match), onJoin)
    }
    return when (val pending = state.pending) {
        is PendingUi.Join -> when (pending.step) {
            PendingStep.Waiting -> EntryShown(
                primary = { CuteButton(stringResource(R.string.online_resume), onResume) }
            )
            PendingStep.Checking -> EntryShown(
                primary = {
                    CuteButton(
                        stringResource(R.string.online_play_match),
                        {},
                        paused = true,
                        status = stringResource(R.string.online_join_checking)
                    )
                }
            )
            PendingStep.NoAnswer -> EntryShown(
                notice = R.string.online_service_unreachable,
                primary = retry
            )
            PendingStep.NotSaved -> EntryShown(R.string.online_sign_in_unreadable, primary = retry)
        }
        is PendingUi.Cancel -> when (pending.step) {
            PendingStep.Checking -> EntryShown(R.string.online_cancel_checking)
            PendingStep.Waiting, PendingStep.NoAnswer -> EntryShown(
                notice = R.string.online_cancel_unconfirmed,
                primary = retry
            )
            PendingStep.NotSaved -> EntryShown(R.string.online_sign_in_unreadable, primary = retry)
        }
        null -> when (val game = state.game) {
            SignedInGame.Checking -> EntryShown(R.string.online_checking)
            SignedInGame.Unreachable ->
                EntryShown(R.string.online_service_unreachable, primary = retry)
            is SignedInGame.Active -> if (state.canChooseTarget) {
                EntryShown(
                    block = {
                        ResumeBlock(game)
                        choice()
                    },
                    primary = {
                        CuteButton(stringResource(R.string.online_resume), onResume)
                        CuteButton(
                            stringResource(R.string.online_play_match),
                            onJoin,
                            kind = ButtonKind.Secondary
                        )
                    }
                )
            } else {
                EntryShown(
                    block = { ResumeBlock(game) },
                    primary = { CuteButton(stringResource(R.string.online_resume), onResume) }
                )
            }
            SignedInGame.None, SignedInGame.Removed, SignedInGame.Expired,
            SignedInGame.Cancelled -> EntryShown(
                when (game) {
                    SignedInGame.Removed -> R.string.online_game_removed
                    SignedInGame.Expired -> R.string.online_expired
                    SignedInGame.Cancelled -> R.string.online_cancelled
                    else -> null
                },
                block = if (state.canChooseTarget) choice else null,
                primary = if (state.canChooseTarget) play else null
            )
        }
    }
}

/**
 * The single-choice match target, 15, 7, 3 and 1 points under “First to” (online-game#C59,
 * C63), best effort from the design system's Button and label: there is no design for it yet.
 * Each option is one selectable row at least 48 dp high; the selected one is filled ink and the
 * rest outlined, and TalkBack hears the group, each option's point units and its selected state.
 */
@Composable
private fun TargetChoice(
    selected: OnlineTarget,
    onSelectTarget: (OnlineTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    val sizes = CuteTheme.sizes
    Column(modifier.fillMaxWidth().selectableGroup()) {
        CapsLabel(
            stringResource(R.string.online_target_choice),
            Modifier.semantics { heading() },
            color = colors.inkSoft
        )
        Spacer(Modifier.height(CuteTheme.spacing.space2))
        Column(verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)) {
            OnlineTarget.entries.forEach { target ->
                val chosen = target == selected
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = sizes.buttonH)
                        .then(
                            if (chosen) {
                                Modifier.background(colors.ink, MaterialTheme.shapes.small)
                            } else {
                                Modifier.border(
                                    CuteTheme.borders.rule,
                                    colors.ink,
                                    MaterialTheme.shapes.small
                                )
                            }
                        )
                        .selectable(
                            selected = chosen,
                            role = Role.RadioButton,
                            onClick = { onSelectTarget(target) }
                        )
                        .padding(
                            horizontal = CuteTheme.spacing.space4,
                            vertical = CuteTheme.spacing.space2
                        ),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        pluralStringResource(R.plurals.points, target.points, target.points),
                        style = CuteTheme.type.action,
                        color = if (chosen) colors.onInk else colors.ink
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun TargetChoicePreview() {
    CuteTheme {
        TargetChoice(selected = OnlineTarget.Fifteen, onSelectTarget = {})
    }
}

/**
 * The Player's game, as Resume shows it: your colour and the game's headline as the board words
 * it from your Seat, naming you as You and the opponent by colour (online-game#C32), or, on your
 * turn while your Clock runs, that it runs (online-game#C67), between rules.
 */
@Composable
private fun ResumeBlock(game: SignedInGame.Active) {
    RuledBlock {
        val snapshot = game.snapshot
        if (snapshot.state == Snapshot.State.Waiting) {
            // Before pairing neither the board nor the assigned colour is shown (C32).
            Column(verticalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space1)) {
                SeatLine(stringResource(R.string.online_waiting))
                BodyText(stringResource(R.string.online_match_title, snapshot.match.target))
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SideSwatch(game.seat, CuteTheme.sizes.cubeStrip)
                Column(Modifier.weight(1f)) {
                    val board = OnlineGameState(snapshot, game.seat, Connection.Current)
                    OnlineBoardView.of(board)?.let { view ->
                        SeatLine(
                            if (view.yourClock == ClockLook.Filled) {
                                stringResource(R.string.online_resume_clock)
                            } else {
                                onlineHeadlineText(view.above.headline).shown
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Choose your name, or Change name (best effort from the design system: the name screen has no
 * design yet). Material's text field, restyled from the tokens, carries the label and the
 * naming rules; an error is announced as it appears and the entered text stays.
 */
@Composable
fun OnlineNameScreen(
    state: OnlineNameState,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit
) {
    val colors = CuteTheme.colors
    val editable = !state.saving && !state.done
    OutsideGameScreen(
        headline = stringResource(
            if (state.firstSignIn) R.string.online_choose_name else R.string.online_change_name
        ),
        buttons = {
            if (state.error == NameFieldError.Unreachable) {
                CuteButton(stringResource(R.string.retry), onRetry)
            }
            CuteButton(
                stringResource(R.string.online_save_name),
                onSave,
                kind = if (state.error == NameFieldError.Unreachable) {
                    ButtonKind.Secondary
                } else {
                    ButtonKind.Primary
                },
                paused = !editable
            )
        }
    ) {
        OutlinedTextField(
            value = state.name,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.online_name)) },
            supportingText = {
                Text(stringResource(R.string.online_name_rules), color = colors.inkSoft)
            },
            isError = state.error != null,
            enabled = editable,
            singleLine = true,
            textStyle = CuteTheme.type.body,
            shape = MaterialTheme.shapes.small,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = colors.ink,
                unfocusedTextColor = colors.ink,
                disabledTextColor = colors.disabledInk,
                errorTextColor = colors.ink,
                focusedContainerColor = colors.white,
                unfocusedContainerColor = colors.white,
                disabledContainerColor = colors.white,
                errorContainerColor = colors.white,
                cursorColor = colors.ink,
                errorCursorColor = colors.ink,
                focusedBorderColor = colors.ink,
                unfocusedBorderColor = colors.ink,
                disabledBorderColor = colors.disabledRule,
                errorBorderColor = colors.ink,
                focusedLabelColor = colors.ink,
                unfocusedLabelColor = colors.inkSoft,
                disabledLabelColor = colors.disabledInk,
                errorLabelColor = colors.ink,
                focusedSupportingTextColor = colors.inkSoft,
                unfocusedSupportingTextColor = colors.inkSoft,
                disabledSupportingTextColor = colors.disabledInk,
                errorSupportingTextColor = colors.inkSoft
            ),
            modifier = Modifier.fillMaxWidth()
        )
        state.error?.let { error ->
            Text(
                stringResource(
                    when (error) {
                        NameFieldError.Taken -> R.string.online_name_taken
                        NameFieldError.Invalid -> R.string.online_invalid_name
                        NameFieldError.Unreachable -> R.string.online_service_unreachable
                    }
                ),
                Modifier.testTag("nameError").semantics { liveRegion = LiveRegionMode.Assertive },
                style = CuteTheme.type.body,
                color = colors.ink
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OnlineEntryPreview() {
    CuteTheme {
        OnlineEntryScreen(
            OnlineEntryState.SignedIn("Ada", SignedInGame.None)
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OnlineJoiningPreview() {
    CuteTheme {
        OnlineEntryScreen(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Checking)
            )
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OnlineNamePreview() {
    CuteTheme {
        OnlineNameScreen(OnlineNameState(true, "Ada"), {}, {}, {})
    }
}
