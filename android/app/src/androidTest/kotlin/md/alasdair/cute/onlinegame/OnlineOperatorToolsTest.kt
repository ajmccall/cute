package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.onlinegame.data.OnlineEndpointFile
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus
import md.alasdair.cute.onlinegame.data.PreassignedSeatFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The debug build's operator inputs: the server address and a preassigned Seat. */
@RunWith(AndroidJUnit4::class)
class OnlineOperatorToolsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "operator-tools-${UUID.randomUUID()}"
    private val folder = context.cacheDir.resolve(name).apply { mkdirs() }
    private val input = folder.resolve("online-seat.json")
    private val endpoint = folder.resolve("online-endpoint.json")
    private val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val seats =
        PreferencesOnlineSeatStore(preferences, context.dataDir.resolve("shared_prefs/$name.xml"))

    @After fun cleanup() {
        context.deleteSharedPreferences(name)
        folder.deleteRecursively()
    }

    private fun load(): OnlineSeatStatus = runBlocking {
        onlineSeatRepository(seats, preassigned = PreassignedSeatFile(input))
            .also { it.load() }.status.value
    }

    @Test
    fun provisionedSeatIsSavedBeforePrivateInputIsRemoved() {
        input.writeText(
            """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
        )
        val seat = OnlineSeat("https://example.test", "game-example", "test-seat")

        assertEquals(OnlineSeatStatus.Seat(seat), load())

        assertEquals(seat, seats.load())
        assertFalse(input.exists())
    }

    @Test
    fun provisionDoesNotOverwriteUnreadableSavedSeatOrDeleteInput() {
        input.writeText(
            """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
        )
        check(preferences.edit().putString("seat", "invalid-record").commit())

        assertEquals(OnlineSeatStatus.CannotRead, load())

        assertEquals("invalid-record", preferences.getString("seat", null))
        assertTrue(input.isFile)
    }

    @Test
    fun noProvisioningInputLeavesThePhoneWithoutASeat() {
        assertEquals(OnlineSeatStatus.NoSeat, load())
        assertNull(seats.load())
    }

    @Test
    fun unusableProvisioningInputIsKeptAndNoSeatIsSaved() {
        val unusable = listOf(
            "not json",
            """{"baseUrl":"https://example.test","gameId":"game-example"}""",
            """{"baseUrl":"https://example.test","gameId":" ","credential":"test-seat"}""",
            """{"baseUrl":"https://example.test","gameId":"game-example","credential":""}""",
            """{"baseUrl":"http://example.test","gameId":"game-example","credential":"test-seat"}"""
        )

        val statuses = unusable.map {
            input.writeText(it)
            load()
        }

        assertEquals(unusable.map { OnlineSeatStatus.CannotRead }, statuses)
        assertNull(seats.load())
        assertTrue(input.isFile)
    }

    @Test
    fun serverAddressIsReadFromTheEndpointFile() {
        endpoint.writeText("""{"baseUrl":"https://192.0.2.10:8443"}""")

        assertEquals("https://192.0.2.10:8443", OnlineEndpointFile(endpoint).read())
    }

    @Test
    fun missingOrUnsafeEndpointFileGivesNoServerAddress() {
        val source = OnlineEndpointFile(endpoint)
        assertThrows(Exception::class.java) { source.read() }
        for (contents in listOf("not json", "{}", """{"baseUrl":"http://192.0.2.10:8443"}""")) {
            endpoint.writeText(contents)
            assertThrows(contents, Exception::class.java) { source.read() }
        }
    }
}
