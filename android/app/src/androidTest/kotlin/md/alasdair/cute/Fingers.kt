package md.alasdair.cute

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.AndroidComposeTestRule

/**
 * Fingers on the screen at times the test chooses, as a person's land and lift: each touch goes
 * to the app's content as the system sends it, at a point in the root, in pixels. Times are
 * uptime milliseconds, from [now], so a test can tap twice within a double-tap's time however
 * long the app takes in between.
 */
class Fingers(private val rule: AndroidComposeTestRule<*, out ComponentActivity>) {
    private val down = linkedMapOf<Int, Offset>()
    private var downTime = 0L

    fun now(): Long = SystemClock.uptimeMillis()

    /** Finger [id] lands at [at] at [time]. */
    fun down(id: Int, at: Offset, time: Long) {
        if (down.isEmpty()) downTime = time
        down[id] = at
        val index = down.keys.indexOf(id)
        send(
            if (down.size == 1) {
                MotionEvent.ACTION_DOWN
            } else {
                MotionEvent.ACTION_POINTER_DOWN or
                    (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            },
            time
        )
    }

    /** Finger [id] lifts where it landed at [time]. */
    fun up(id: Int, time: Long) {
        val index = down.keys.indexOf(id)
        send(
            if (down.size == 1) {
                MotionEvent.ACTION_UP
            } else {
                MotionEvent.ACTION_POINTER_UP or
                    (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            },
            time
        )
        down.remove(id)
    }

    /** One finger taps [at], landing at [time] and lifting [TAP_MILLIS] later. */
    fun tap(at: Offset, time: Long = now()) {
        down(0, at, time)
        up(0, time + TAP_MILLIS)
    }

    private fun send(action: Int, time: Long) {
        val ids = down.keys.toList()
        val properties = ids.map { id ->
            MotionEvent.PointerProperties().apply {
                this.id = id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()
        val coords = ids.map { id ->
            MotionEvent.PointerCoords().apply {
                x = down.getValue(id).x
                y = down.getValue(id).y
                pressure = 1f
                size = 1f
            }
        }.toTypedArray()
        val event = MotionEvent.obtain(
            downTime,
            time,
            action,
            ids.size,
            properties,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
        rule.runOnUiThread {
            content().dispatchTouchEvent(event)
            event.recycle()
        }
        rule.waitForIdle()
    }

    /** The view holding the app's composition, whose origin is the root's. */
    private fun content(): View =
        rule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    companion object {
        /** How long a quick tap stays down. */
        const val TAP_MILLIS = 40L
    }
}
