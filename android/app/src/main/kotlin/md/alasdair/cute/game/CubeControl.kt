package md.alasdair.cute.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import md.alasdair.cute.chess.Side
import md.alasdair.cute.ui.components.TapSafeguard
import md.alasdair.cute.ui.components.outline
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * What the cube does while it is live (local-game, The cube as the control): a double-tap, and
 * a screen reader's activation, do [activate], named [activateLabel]; screen readers also get
 * [actions]; and a drag let go at a point in the root does what [dropAt] returns for that point,
 * or nothing.
 */
class CubeControls(
    val activateLabel: String,
    val activate: () -> Unit,
    val actions: List<CustomAccessibilityAction>,
    val dropAt: (Offset) -> (() -> Unit)?
)

/**
 * Where a dragged cube can be let go, in root coordinates: the board's frame and the strips at
 * the top and bottom of the board, whatever sides they show now.
 */
class CubeTargets {
    var frame: LayoutCoordinates? = null
    var top: LayoutCoordinates? = null
    var bottom: LayoutCoordinates? = null

    /** Whether [point] is anywhere inside the board's frame. */
    fun overBoard(point: Offset): Boolean = frame.contains(point, margin = 0f)

    /** Whether [point] is on the [top] or bottom strip, or within [margin] px of its edge. */
    fun nearStrip(top: Boolean, point: Offset, margin: Float): Boolean =
        (if (top) this.top else bottom).contains(point, margin)

    private fun LayoutCoordinates?.contains(point: Offset, margin: Float): Boolean {
        val coordinates = this?.takeIf { it.isAttached } ?: return false
        val origin = coordinates.localToRoot(Offset.Zero)
        val size = coordinates.size
        return point.x >= origin.x - margin &&
            point.x <= origin.x + size.width + margin &&
            point.y >= origin.y - margin &&
            point.y <= origin.y + size.height + margin
    }
}

/**
 * The cube as a control (design: Cube; local-game#C26 to C29): drawn at [size] in a slot of that
 * size, with a touch area of at least the 48 dp minimum centred on it. A screen reader gets one
 * button named [label], with [hint], and, while [controls] are given, its activation and actions.
 * While live it doubles or takes on a double-tap; a drag follows the finger, keeping its raised
 * edge, with a dashed outline where it was, and when let go does what [CubeControls.dropAt]
 * says, or returns to its place. A cube gesture that acts gives one light haptic; a single tap
 * does nothing, and so does any gesture without [controls]. [onDragging] says when a drag starts
 * and ends, so the caller can draw the cube over its neighbours; [onDrawnAt] gives where the cube
 * is drawn, [onLetGo] how far it was dragged when let go to act, and [hidden] leaves it undrawn
 * while the caller shows it travelling.
 */
@Composable
fun CubeControl(
    cube: CubeView,
    size: Dp,
    label: String,
    hint: String?,
    controls: CubeControls?,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    onDragging: (Boolean) -> Unit = {},
    onDrawnAt: (LayoutCoordinates) -> Unit = {},
    onLetGo: (Offset) -> Unit = {}
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(controls)
    val dragging by rememberUpdatedState(onDragging)
    val letGo by rememberUpdatedState(onLetGo)
    var drag by remember { mutableStateOf(Offset.Zero) }
    var held by remember { mutableStateOf(false) }
    val touch = maxOf(size, CuteTheme.sizes.tapMin)
    val placed = remember { Placed() }
    Box(
        modifier
            .touchArea(size, touch)
            .onPlaced { placed.coordinates = it }
            .semantics {
                role = Role.Button
                contentDescription = label
                hint?.let { hintText = it }
                controls?.let {
                    onClick(it.activateLabel) {
                        it.activate()
                        true
                    }
                    customActions = it.actions
                }
            }
            .pointerInput(controls != null) {
                if (controls == null) return@pointerInput
                val slop = DRAG_START.toPx()
                var lastTapUp: Long? = null
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var position = down.position
                    var liftedAt = down.uptimeMillis
                    var moved = false
                    var lifted = false
                    try {
                        do {
                            val change = awaitPointerEvent().changes
                                .firstOrNull { it.id == down.id } ?: break
                            position = change.position
                            liftedAt = change.uptimeMillis
                            lifted = change.changedToUp()
                            if (!moved && (position - down.position).getDistance() > slop) {
                                moved = true
                                held = true
                                dragging(true)
                            }
                            if (moved) {
                                change.consume()
                                drag = position - down.position
                            }
                            // A touch the system cancels, as for a back swipe, ends without lifting.
                        } while (change.pressed)
                        val controls = current
                        when {
                            !lifted || controls == null -> Unit
                            moved -> {
                                val act = controls.dropAt(
                                    (placed.coordinates ?: return@awaitEachGesture)
                                        .localToRoot(position)
                                )
                                if (act != null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    letGo(drag)
                                    act()
                                }
                                lastTapUp = null
                            }
                            isSecondTap(lastTapUp, down.uptimeMillis) -> {
                                lastTapUp = null
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                controls.activate()
                            }
                            // A single tap does nothing, unless another follows it in time.
                            else -> lastTapUp = liftedAt
                        }
                    } finally {
                        // Also when the cube stops being live mid-drag, which cancels the gesture.
                        if (moved) {
                            held = false
                            dragging(false)
                            val from = drag
                            scope.launch {
                                val back = Animatable(from, Offset.VectorConverter)
                                val ease = tween<Offset>(
                                    RETURN_MILLIS,
                                    easing = FastOutSlowInEasing
                                )
                                back.animateTo(Offset.Zero, ease) { drag = value }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (held || drag != Offset.Zero) {
            Box(Modifier.size(size).outline(CuteTheme.colors.ink, CuteTheme.borders.rule, true))
        }
        Cube(
            cube.stake,
            cube.state,
            size,
            Modifier.onPlaced(onDrawnAt).graphicsLayer {
                translationX = drag.x
                translationY = drag.y
                alpha = if (hidden) 0f else 1f
            }
        )
    }
}

/** Where the cube's touch area was last placed, which a drag let go is measured from. */
private class Placed {
    var coordinates: LayoutCoordinates? = null
}

/**
 * Lays this out [touch] square, centred on a slot [drawn] square, so its touch area grows and
 * the slot doesn't (design: Native differences, touch targets).
 */
private fun Modifier.touchArea(drawn: Dp, touch: Dp): Modifier = layout { measurable, _ ->
    val slot = drawn.roundToPx()
    val area = touch.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(area, area))
    layout(slot, slot) { placeable.place((slot - area) / 2, (slot - area) / 2) }
}

/** Whether a tap coming down at [downAt] follows one lifted at [lastTapUp] closely enough. */
private fun isSecondTap(lastTapUp: Long?, downAt: Long): Boolean =
    lastTapUp != null && downAt - lastTapUp in 0..TapSafeguard.DOUBLE_TAP_MILLIS

/** A cube let go this near a strip counts as let go on it (design: The cube, Gestures). */
internal val CUBE_DROP_MARGIN = 24.dp

/** A drag starts once the finger has moved this far (design: Input timing). */
internal val DRAG_START = 6.dp

/** A cube or piece let go elsewhere returns to its place over this time. */
internal const val RETURN_MILLIS = 200

@Preview
@Composable
private fun CubeControlPreview() {
    CuteTheme {
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4)
        ) {
            CubeControl(
                CubeView(1, CubePlace.Free(Side.White), CubeState.Live),
                40.dp,
                "Doubling cube at 1, free.",
                null,
                null
            )
        }
    }
}

/**
 * The cube travelling between a strip and the centre of the board (design: Motion and
 * feedback): from where it was last drawn, or where a drag let it go, to its new place, drawn
 * as it was until it arrives. Remembered for one game screen with [rememberCubeTravel]; the
 * cube in its new place stays [hiding] until it has arrived.
 */
class CubeTravel(initial: CubePlace?, initialCube: CubeView?) {
    /** The layout the places are measured in: the game screen's column. */
    var content: LayoutCoordinates? = null
    private val drawnAt = mutableMapOf<CubePlace, Rect>()
    private var letGo = Offset.Zero
    private var shown by mutableStateOf(initial)
    private var shownCube by mutableStateOf(initialCube)
    private var trip by mutableStateOf<Trip?>(null)
    private val progress = Animatable(0f)

    /** Records that the cube in [place] is drawn at [coordinates]. */
    fun drawn(place: CubePlace, coordinates: LayoutCoordinates) {
        val content = content?.takeIf { it.isAttached } ?: return
        if (coordinates.isAttached) {
            drawnAt[place] = content.localBoundingBoxOf(coordinates, clipBounds = false)
        }
    }

    /** Records that a drag let the cube go [offset] from its place, to act. */
    fun letGo(offset: Offset) {
        letGo = offset
    }

    /** Whether the cube in [place] waits for the travelling cube to arrive. */
    fun hiding(place: CubePlace?): Boolean = trip != null || travels(shown, place)

    /** Takes the cube from where it was shown to [place], where it is [cube] now. */
    suspend fun travelTo(place: CubePlace?, cube: CubeView?) {
        val from = shown?.let { drawnAt[it] }?.translate(letGo)
        val dragged = letGo != Offset.Zero
        val view = shownCube
        letGo = Offset.Zero
        try {
            if (!travels(shown, place) || from == null || view == null || place == null) return
            withFrameNanos { }
            val to = drawnAt[place] ?: return
            trip = Trip(view, from, to)
            progress.snapTo(0f)
            val millis = if (dragged) SETTLE_MILLIS else TRAVEL_MILLIS
            progress.animateTo(1f, tween(millis, easing = FastOutSlowInEasing))
        } finally {
            trip = null
            shown = place
            shownCube = cube
        }
    }

    /** The travelling cube, drawn over the column at its place on the way. */
    @Composable
    fun InTransit() {
        val trip = trip ?: return
        val density = LocalDensity.current
        val size = with(density) { trip.from.width.toDp() }
        Cube(
            trip.cube.stake,
            trip.cube.state,
            size,
            Modifier.graphicsLayer {
                val t = progress.value
                val scale = 1f + (trip.to.width / trip.from.width - 1f) * t
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = trip.from.left + (trip.to.left - trip.from.left) * t
                translationY = trip.from.top + (trip.to.top - trip.from.top) * t
                scaleX = scale
                scaleY = scale
            }
        )
    }

    private class Trip(val cube: CubeView, val from: Rect, val to: Rect)

    private companion object {
        /** Only a trip to or from the centre travels; the board turns at once. */
        fun travels(from: CubePlace?, to: CubePlace?) = from != null &&
            to != null &&
            from != to &&
            (from == CubePlace.Centre || to == CubePlace.Centre)

        const val TRAVEL_MILLIS = 200
        const val SETTLE_MILLIS = 120
    }
}

/** A [CubeTravel] for this game screen, taking the cube along as its [place] changes. */
@Composable
fun rememberCubeTravel(cube: CubeView?): CubeTravel {
    val travel = remember { CubeTravel(cube?.place, cube) }
    LaunchedEffect(cube?.place) { travel.travelTo(cube?.place, cube) }
    return travel
}
