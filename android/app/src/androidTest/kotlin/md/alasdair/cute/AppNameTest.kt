package md.alasdair.cute

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's name (home#C9): never "Cute" or "Chess Up To Eleven" in anything the app can show.
 * LaunchArtworkTest checks the label under the icon; HomeAccessibilityTest and AboutTest the
 * full name.
 */
@RunWith(AndroidJUnit4::class)
class AppNameTest {
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @Test
    fun noShownTextNamesTheAppCuteOrChessUpToEleven() {
        val texts = R.string::class.java.fields.map { resources.getString(it.getInt(null)) }
        assertTrue("the app has strings to check", texts.size > 100)
        val wrong = texts.filter {
            it.contains("Cute") || it.contains("Up To Eleven", ignoreCase = true)
        }
        assertEquals("texts naming the app wrongly", emptyList<String>(), wrong)
    }
}
