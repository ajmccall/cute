package md.alasdair.cute

import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Color
import android.util.TypedValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What Android draws before the app's first frame, from the launcher activity's theme
 * (home#C10, C11): the system splash on paper, the mark as its icon with no icon background,
 * the wordmark as its branding image, and paper behind the app once the splash goes.
 * The splash itself is the system's; the device check captures it on a cold start.
 */
@RunWith(AndroidJUnit4::class)
class LaunchArtworkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val theme = context.resources.newTheme().apply {
        val activity = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            PackageManager.ComponentInfoFlags.of(0)
        )
        applyStyle(activity.themeResource, true)
    }

    @Test fun splashShowsTheMarkAndWordmarkOnPaper() {
        assertEquals(PAPER, color(android.R.attr.windowSplashScreenBackground))
        assertEquals(
            R.drawable.splash_icon,
            resource(android.R.attr.windowSplashScreenAnimatedIcon)
        )
        assertEquals(
            R.drawable.splash_branding,
            resource(android.R.attr.windowSplashScreenBrandingImage)
        )
        assertEquals(
            "the mark has no icon background",
            0,
            Color.alpha(color(android.R.attr.windowSplashScreenIconBackgroundColor))
        )
    }

    @Test fun appGroundIsPaperBehindTheFirstFrame() {
        assertEquals(PAPER, color(android.R.attr.windowBackground))
    }

    @Test fun launcherLabelIsUpTo11() {
        assertEquals(
            "Up to 11",
            context.applicationInfo.loadLabel(context.packageManager).toString()
        )
    }

    private fun color(attribute: Int): Int {
        val value = TypedValue()
        check(theme.resolveAttribute(attribute, value, true)) { "attribute $attribute unset" }
        return value.data
    }

    private fun resource(attribute: Int): Int {
        val value = TypedValue()
        check(theme.resolveAttribute(attribute, value, false)) { "attribute $attribute unset" }
        return value.resourceId.takeIf { it != 0 } ?: value.data
    }

    private companion object {
        const val PAPER = 0xFFF7F6F2.toInt()
    }
}
