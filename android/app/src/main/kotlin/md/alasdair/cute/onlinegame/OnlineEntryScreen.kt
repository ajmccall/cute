package md.alasdair.cute.onlinegame

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.R
import md.alasdair.cute.localgame.BoardStatus
import md.alasdair.cute.localgame.statusSentence
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import md.alasdair.cute.ui.components.Banner
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.ButtonKind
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
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    LaunchedEffect(state) {
        when (val shown = state) {
            is OnlineEntryState.Joined -> {
                viewModel.gameOpened(shown.gameId)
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

@Composable
fun OnlineGameRoute(
    viewModel: OnlineGameSeatViewModel = hiltViewModel(),
    onSignedOut: () -> Unit = {},
    onHome: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gameId = (state as? OnlineEntryState.Ready)?.gameId
    if (gameId != null) {
        val game = hiltViewModel<OnlineGameViewModel, OnlineGameViewModel.Factory>(
            key = gameId,
            creationCallback = { factory -> factory.create(gameId) }
        )
        OnlineGameScreen(
            game,
            onCancel = viewModel::cancelWaiting,
            onJoinNew = viewModel::joinAnother,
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
    onChangeName: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onUp: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        val signIn = stringResource(R.string.online_sign_in)
        val retry = stringResource(R.string.retry)
        val resume = stringResource(R.string.online_resume)
        val join = stringResource(R.string.online_join_game)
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
                primary = { CuteButton(join, {}, paused = true, status = joining) }
            )
            is OnlineEntryState.Ready -> EntryShown(primary = { CuteButton(resume, onResume) })
            is OnlineEntryState.SignedIn -> signedIn(state, onResume, onRetry, onJoin)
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
    onJoin: () -> Unit
): EntryShown {
    val retry: @Composable ColumnScope.() -> Unit = {
        CuteButton(stringResource(R.string.retry), onRetry)
    }
    val join: @Composable ColumnScope.() -> Unit = {
        CuteButton(stringResource(R.string.online_join_game), onJoin)
    }
    return when (val pending = state.pending) {
        is PendingUi.Join -> when (pending.step) {
            PendingStep.Waiting -> EntryShown(
                primary = { CuteButton(stringResource(R.string.online_resume), onResume) }
            )
            PendingStep.Checking -> EntryShown(
                primary = {
                    CuteButton(
                        stringResource(R.string.online_join_game),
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
            SignedInGame.None -> EntryShown(primary = join)
            SignedInGame.Removed -> EntryShown(R.string.online_game_removed, primary = join)
            SignedInGame.Expired -> EntryShown(R.string.online_expired, primary = join)
            SignedInGame.Cancelled -> EntryShown(R.string.online_cancelled, primary = join)
            SignedInGame.Unreachable ->
                EntryShown(R.string.online_service_unreachable, primary = retry)
            is SignedInGame.Active -> EntryShown(
                block = { ResumeBlock(game) },
                primary = {
                    CuteButton(stringResource(R.string.online_resume), onResume)
                    if (game.snapshot.state == Snapshot.State.Finished) {
                        CuteButton(
                            stringResource(R.string.online_join_game),
                            onJoin,
                            kind = ButtonKind.Secondary
                        )
                    }
                }
            )
        }
    }
}

/** The Player's game, as Resume shows it: your colour and the game's status, between rules. */
@Composable
private fun ResumeBlock(game: SignedInGame.Active) {
    RuledBlock {
        Row(
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SeatSwatch(game.seat, CuteTheme.sizes.cubeStrip)
            Column(Modifier.weight(1f)) {
                val snapshot = game.snapshot
                when (snapshot.state) {
                    Snapshot.State.Waiting -> SeatLine(stringResource(R.string.online_waiting))
                    Snapshot.State.AwaitingAutomatic ->
                        SeatLine(stringResource(R.string.automatic_title))
                    else -> snapshot.status(game.seat)?.let { SeatLine(statusLine(it)) }
                }
            }
        }
    }
}

/** The game's status as the board words it, as one line of the Resume block. */
@Composable
private fun statusLine(status: BoardStatus): String {
    val sentence = statusSentence(status)
    val words = listOfNotNull(
        sentence.side?.let { sideName(it) },
        sentence.reason?.let { stringResource(it) },
        sentence.points?.let { pluralStringResource(R.plurals.points, it, it) }
    )
    return stringResource(sentence.text, *words.toTypedArray())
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
            shape = RoundedCornerShape(CuteTheme.radii.sm),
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
