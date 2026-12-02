package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import md.alasdair.cute.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class OnlineSeatStoreTest {
    @Test
    fun pendingDoubleActionSurvivesStoreReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val seat = OnlineSeat(
                "https://example.test",
                "game",
                "credential",
                MoveAction("same-id", 7, kind = "offerDouble")
            )
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, Context.MODE_PRIVATE),
                file
            )
                .save(seat)
            assertEquals(
                seat,
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                ).load()
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun confirmedRemovalClearsOnlyTheMatchingSeatAndSurvivesReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                )
            val seat = OnlineSeat("https://example.test", "old-game", "old-credential")
            store.save(seat)
            assertThrows(Exception::class.java) {
                store.clearRemoved("https://example.test", "other")
            }
            assertEquals(seat, store.load())
            store.clearRemoved(seat.baseUrl, seat.credential)
            assertNull(
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                ).load()
            )
            val fresh = OnlineSeat("https://example.test", "new-game", "new-credential")
            store.save(fresh)
            assertEquals(fresh, store.load())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun onlineSeatIsExcludedFromBothBackupTransportsWithoutExcludingLocalMatch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val policies = mutableMapOf<String, MutableSet<Pair<String, String>>>()
        var section: String? = null
        context.resources.getXml(R.xml.online_data_extraction).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG) {
                    when (xml.name) {
                        "cloud-backup", "device-transfer" -> {
                            section = xml.name
                            policies[xml.name] = mutableSetOf()
                        }
                        "include" -> throw AssertionError("Unexpected restrictive include rule")
                        "exclude" -> policies.getValue(requireNotNull(section)).add(
                            requireNotNull(xml.getAttributeValue(null, "domain")) to
                                requireNotNull(xml.getAttributeValue(null, "path"))
                        )
                    }
                }
            }
        }
        val expected = setOf(
            "sharedpref" to "${OnlineStoreModule.PREFERENCES_NAME}.xml",
            "sharedpref" to "${OnlineStoreModule.PREFERENCES_NAME}.xml.bak",
            "file" to "online-checkpoint.json",
            "file" to "online-seat.json",
            "file" to "online-real-service-test.json"
        )
        assertEquals(expected, policies["cloud-backup"])
        assertEquals(expected, policies["device-transfer"])
    }

    @Test
    fun recordMissingPendingFieldIsUnreadableNotAResolvedAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            check(
                prefs.edit().putString(
                    "seat",
                    """{"baseUrl":"https://example.test","gameId":"game","credential":"seat"}"""
                ).commit()
            )
            val store =
                PreferencesOnlineSeatStore(prefs, context.dataDir.resolve("shared_prefs/$name.xml"))
            assertThrows(Exception::class.java) { store.load() }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun damagedOnDiskPreferencesAreNotReadAsCachedSeatOrOverwritten() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                )
            val seat = OnlineSeat("https://example.test", "game-example", "test-seat")
            store.save(seat)
            file.writeText("<broken>")
            val damaged = file.readBytes()
            assertThrows(Exception::class.java) { store.load() }
            assertThrows(Exception::class.java) { store.save(seat) }
            assertThrows(Exception::class.java) {
                store.clearRemoved(seat.baseUrl, seat.credential)
            }
            org.junit.Assert.assertArrayEquals(damaged, file.readBytes())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun unsafeSeatConfigurationIsNotSaved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        try {
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            assertThrows(Exception::class.java) {
                store.save(OnlineSeat("http://example.test", "game", "seat"))
            }
            assertNull(store.load())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun provisionDoesNotOverwriteUnreadableSavedSeatOrDeleteInput() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val input = context.cacheDir.resolve("online-input-${UUID.randomUUID()}")
        try {
            input.writeText(
                """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
            )
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            check(preferences.edit().putString("seat", "invalid-record").commit())
            val store =
                PreferencesOnlineSeatStore(
                    preferences,
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            assertThrows(Exception::class.java) { store.importPreassigned(input) }
            assertEquals("invalid-record", preferences.getString("seat", null))
            org.junit.Assert.assertTrue(input.isFile)
        } finally {
            input.delete()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun provisionedSeatIsSavedBeforePrivateInputIsRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val input = context.cacheDir.resolve("online-input-${UUID.randomUUID()}")
        try {
            input.writeText(
                """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
            )
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            val seat = store.importPreassigned(input)
            assertEquals(OnlineSeat("https://example.test", "game-example", "test-seat"), seat)
            assertEquals(seat, store.load())
            org.junit.Assert.assertFalse(input.exists())
        } finally {
            input.delete()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun seatAndUnresolvedActionSurviveAStoreReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        try {
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            assertNull(store.load())
            val seat = OnlineSeat(
                "https://example.test",
                "game-example",
                "private-seat",
                MoveAction("8327a1aa-0f32-4ef3-bf91-d21bd80728a7", 4, "e2", "e4")
            )
            store.save(seat)
            val reopened =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            assertEquals(seat, reopened.load())
            val onDisk = context.dataDir.resolve("shared_prefs/$name.xml")
            org.junit.Assert.assertTrue(onDisk.isFile && onDisk.length() > 0)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun unreadableSavedSeatIsNotTreatedAsAbsentOrOverwritten() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        try {
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            check(preferences.edit().putString("seat", "invalid-record").commit())
            val store =
                PreferencesOnlineSeatStore(
                    preferences,
                    context.dataDir.resolve("shared_prefs/$name.xml")
                )
            assertThrows(Exception::class.java) { store.load() }
            assertEquals("invalid-record", preferences.getString("seat", null))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
