package md.alasdair.cute

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice

/** Inject the system edge gesture; callers wait for their destination's visible result. */
fun nativeBackGesture() {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val config = Configurator.getInstance()
    val previousTimeout = config.waitForIdleTimeout
    config.setWaitForIdleTimeout(0)
    try {
        device.swipe(
            1,
            device.displayHeight / 2,
            device.displayWidth * 3 / 4,
            device.displayHeight / 2,
            60
        )
    } finally {
        config.setWaitForIdleTimeout(previousTimeout)
    }
}
