package md.alasdair.cute.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * The tap safeguard for one screen (design: Input timing; local-game#C32), with no input delay:
 * every tap acts the moment it lands, except the second tap of a double-tap whose first tap was
 * on a control that has since gone. That tap, coming down within 360 ms of the first one's lift
 * and within 24 dp of it, is ignored, and so is any tap that follows it as closely. A first tap
 * on a new screen always counts, because each screen has its own safeguard.
 *
 * A touch already down when a control appears never acts on it: Compose sends a pointer only to
 * the controls it came down on. A control that changes what it does, such as Black's Continue
 * in the place of White's, must therefore be a new control, not the old one reused: give its
 * content a `key` that changes with it.
 *
 * [TapSafeguarded] provides one to a screen; [Modifier.tapGuarded] marks a control it guards.
 */
class TapSafeguard internal constructor() {
    /** The pointers down now, each with the control it came down on, if it is guarded. */
    private val down = mutableMapOf<PointerId, Tap>()

    /** The pointers down now that the safeguard keeps from every control. */
    private val ignored = mutableSetOf<PointerId>()

    /** The last tap lifted. */
    private var last: Tap? = null

    /** Records that [pointer] came down on [control]: the guarded control nearest it. */
    internal fun landedOn(pointer: PointerId, control: Modifier.Node) {
        down[pointer]?.control = control
    }

    /** Whether [pointer], still down, came down on a control the safeguard guards. */
    internal fun isOnControl(pointer: PointerId): Boolean = down[pointer]?.control != null

    /** Sees each pointer event before any control does, and keeps ignored taps from them. */
    internal fun watch(event: PointerEvent, slop: Float) {
        event.changes.forEach { change ->
            val id = change.id
            if (change.changedToDownIgnoreConsumed()) {
                if (followsAGoneControl(change.position, change.uptimeMillis, slop)) {
                    ignored += id
                } else {
                    down[id] = Tap(change.position, control = null)
                }
            }
            if (id in ignored) {
                change.consume()
                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                    ignored -= id
                    // A tap that follows as closely is ignored too.
                    last?.liftedAt = change.uptimeMillis
                }
            } else if (!change.pressed) {
                down.remove(id)?.let { tap ->
                    tap.liftedAt = change.uptimeMillis
                    last = tap
                }
            }
        }
    }

    private fun followsAGoneControl(at: Offset, downAt: Long, slop: Float): Boolean {
        val last = last ?: return false
        val control = last.control ?: return false
        return !control.isAttached &&
            downAt - last.liftedAt in 0..DOUBLE_TAP_MILLIS &&
            (at - last.at).getDistance() <= slop
    }

    private class Tap(val at: Offset, var control: Modifier.Node?) {
        var liftedAt: Long = 0
    }

    companion object {
        /**
         * A second tap comes down within this time of the first one's lift (design: Input
         * timing). The cube's double-tap uses the same time.
         */
        const val DOUBLE_TAP_MILLIS = 360L

        /** And within this distance of it. */
        val DOUBLE_TAP_SLOP = 24.dp
    }
}

/** The safeguard of the screen a control is on, or none outside a guarded screen. */
val LocalTapSafeguard = staticCompositionLocalOf<TapSafeguard?> { null }

/**
 * Guards the controls of one screen, [content], with a [TapSafeguard]. The screen puts the
 * modifier it is given on its root, so the safeguard sees every touch before any control does.
 */
@Composable
fun TapSafeguarded(content: @Composable (Modifier) -> Unit) {
    val safeguard = remember { TapSafeguard() }
    CompositionLocalProvider(LocalTapSafeguard provides safeguard) {
        content(
            Modifier.pointerInput(safeguard) {
                val slop = TapSafeguard.DOUBLE_TAP_SLOP.toPx()
                awaitPointerEventScope {
                    while (true) {
                        safeguard.watch(awaitPointerEvent(PointerEventPass.Initial), slop)
                    }
                }
            }
        )
    }
}

/**
 * Marks this as a control the screen's [TapSafeguard] guards: a tap on it, once it has gone,
 * keeps the double-tap's second tap from whatever has taken its place.
 */
fun Modifier.tapGuarded(): Modifier = this then TapGuardedElement

private data object TapGuardedElement : ModifierNodeElement<TapGuardedNode>() {
    override fun create() = TapGuardedNode()

    override fun update(node: TapGuardedNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "tapGuarded"
    }
}

private class TapGuardedNode :
    Modifier.Node(),
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {
    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (pass != PointerEventPass.Initial) return
        val safeguard = currentValueOf(LocalTapSafeguard) ?: return
        pointerEvent.changes
            .filter { it.changedToDownIgnoreConsumed() && !it.isConsumed }
            .forEach { safeguard.landedOn(it.id, this) }
    }

    override fun onCancelPointerInput() = Unit
}
