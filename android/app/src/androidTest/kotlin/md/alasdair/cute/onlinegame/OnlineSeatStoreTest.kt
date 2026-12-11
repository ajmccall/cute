package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import md.alasdair.cute.R
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class OnlineSeatStoreTest {
    @Test
    fun savedSeatIsEncryptedAndReopens() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val cancelId = "7ff76cbf-4863-4728-a83f-7f23c6d92d4c"
            val seat =
                OnlineSeat("https://example.test", "game", "secret-credential", cancelId = cancelId)
            val store =
                PreferencesOnlineSeatStore(
                    context.getSharedPreferences(name, Context.MODE_PRIVATE),
                    file
                )
            store.save(seat)
            org.junit.Assert.assertFalse(file.readText().contains("secret-credential"))
            org.junit.Assert.assertFalse(file.readText().contains(cancelId))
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
    fun legacySeatAndPendingActionMigrateAndReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val legacy = """{"baseUrl":"https://example.test","gameId":"game",""" +
                """"credential":"legacy-secret","pending":{"actionId":"action",""" +
                """"expectedRevision":7,"kind":"move","from":"e2","to":"e4","promotion":null}}"""
            check(prefs.edit().putString("seat", legacy).commit())
            val seat =
                OnlineSeat(
                    "https://example.test",
                    "game",
                    "legacy-secret",
                    MoveAction("action", 7, "e2", "e4")
                )
            assertEquals(seat, PreferencesOnlineSeatStore(prefs, file).load())
            org.junit.Assert.assertFalse(file.readText().contains("legacy-secret"))
            assertEquals(seat, PreferencesOnlineSeatStore(prefs, file).load())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun failedMigrationKeepsLegacyRecordForRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val legacy = """{"baseUrl":"https://example.test","gameId":"game",""" +
                """"credential":"legacy-secret","pending":null}"""
            check(prefs.edit().putString("seat", legacy).commit())
            val before = file.readBytes()
            val failing = object : android.content.SharedPreferences by prefs {
                override fun edit(): android.content.SharedPreferences.Editor {
                    val editor = prefs.edit()
                    return object : android.content.SharedPreferences.Editor by editor {
                        override fun putString(key: String?, value: String?) = apply {
                            editor.putString(key, value)
                        }

                        override fun commit() = false
                    }
                }
            }
            assertThrows(Exception::class.java) { PreferencesOnlineSeatStore(failing, file).load() }
            org.junit.Assert.assertArrayEquals(before, file.readBytes())
            assertEquals(
                OnlineSeat("https://example.test", "game", "legacy-secret"),
                PreferencesOnlineSeatStore(prefs, file).load()
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun damagedEncryptedSeatCannotBeOverwrittenOrCleared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val store = PreferencesOnlineSeatStore(prefs, file)
            val seat = OnlineSeat("https://example.test", "game", "credential")
            store.save(seat)
            check(prefs.edit().putString("seat", "encrypted-v1:AAAA").commit())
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
    fun pendingAutomaticAnswerSurvivesStoreReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-store-test-${UUID.randomUUID()}"
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        try {
            val seat = OnlineSeat(
                "https://example.test",
                "game",
                "credential",
                MoveAction(
                    "same-id",
                    12,
                    decisionId = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                    answer = "stop",
                    kind = "answerAutomatic"
                )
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
            org.junit.Assert.assertFalse(file.readText().contains("7d1c8a3e"))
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
