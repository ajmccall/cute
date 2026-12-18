package md.alasdair.cute.localgame

import md.alasdair.cute.game.CubeState

/** Whether the board shows the cube live, for the side to move to offer (local-game#C26). */
internal val LocalGameUiState.cubeLive: Boolean
    get() = GameScreen.of(this)?.cube?.state == CubeState.Live

/** Whether the board marks a king in check (local-game#C38). */
internal val LocalGameUiState.kingInCheck: Boolean get() = GameScreen.of(this)?.check != null
