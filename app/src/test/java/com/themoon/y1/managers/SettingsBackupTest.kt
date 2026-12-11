package com.themoon.y1.managers

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SettingsBackupTest {

    private fun sourcePrefs(): Map<String, SharedPreferences> {
        val app = MapPrefs()
        app.map["is_24h_format"] = true
        app.map["volume_limit_max"] = 12
        app.map["video_pos_/storage/sdcard1/Movies/a.mp4"] = 123456789012L
        app.map["radio_level"] = 0.75f
        app.map["app_theme_name"] = "Classic Dark"
        app.map["custom_menu_order"] = "btn_music,btn_now"
        app.map["hide_btn_btn_videos"] = true
        app.map["rating_/storage/sdcard1/Music/Session Token/song.mp3"] = 5
        app.map["favorite_songs_set"] = setOf("/storage/sdcard1/Music/b.mp3", "/storage/sdcard1/Music/a.mp3")
        app.map["lastfm_username"] = "me"
        app.map["lastfm_password"] = "secret"
        app.map["last_played_song_path"] = "/x.mp3"
        app.map["has_saved_playback_state"] = true
        val music = MapPrefs()
        music.map["hide_music_btn_genres"] = true
        val jellyfin = MapPrefs()
        jellyfin.map["download_covers"] = false
        jellyfin.map["access_token"] = "tok"
        jellyfin.map["server_url"] = "http://server"
        jellyfin.map["password"] = "pw"
        return linkedMapOf("AppPrefs" to app, "Y1_SETTINGS" to music, "Y1_JELLYFIN" to jellyfin)
    }

    @Test
    fun roundTripKeepsValuesAndTypes() {
        val json = SettingsBackup.toJson(sourcePrefs(), "1.0", 1000L).toString(2)
        val backup = SettingsBackup.parse(json)
        assertEquals(1000L, backup.createdMs)

        val target = MapPrefs()
        target.map["lastfm_password"] = "keep-me"
        target.map["old_setting"] = "remove-me"
        target.map["last_played_song_path"] = "/keep.mp3"
        val music = MapPrefs()
        val jellyfin = MapPrefs()
        jellyfin.map["access_token"] = "my-token"
        SettingsBackup.apply(backup, mapOf("AppPrefs" to target, "Y1_SETTINGS" to music, "Y1_JELLYFIN" to jellyfin))

        val m = target.map
        assertEquals(true, m["is_24h_format"])
        assertEquals(12, m["volume_limit_max"])
        assertEquals(123456789012L, m["video_pos_/storage/sdcard1/Movies/a.mp4"])
        assertEquals(0.75f, m["radio_level"])
        assertEquals("Classic Dark", m["app_theme_name"])
        assertEquals("btn_music,btn_now", m["custom_menu_order"])
        assertEquals(true, m["hide_btn_btn_videos"])
        assertEquals(5, m["rating_/storage/sdcard1/Music/Session Token/song.mp3"])
        assertEquals(setOf("/storage/sdcard1/Music/a.mp3", "/storage/sdcard1/Music/b.mp3"), m["favorite_songs_set"])
        // Secrets and device state stay as they are on the device.
        assertEquals("keep-me", m["lastfm_password"])
        assertEquals("/keep.mp3", m["last_played_song_path"])
        assertFalse(m.containsKey("lastfm_username"))
        assertFalse(m.containsKey("has_saved_playback_state"))
        // Keys that the backup does not have are removed.
        assertFalse(m.containsKey("old_setting"))

        assertEquals(true, music.map["hide_music_btn_genres"])
        assertEquals(false, jellyfin.map["download_covers"])
        assertEquals("my-token", jellyfin.map["access_token"])
        assertNull(jellyfin.map["server_url"])
    }

    @Test
    fun exportHasNoSecrets() {
        val json = SettingsBackup.toJson(sourcePrefs()).toString()
        assertFalse(json.contains("secret"))
        assertFalse(json.contains("\"tok\""))
        assertFalse(json.contains("http://server"))
        assertFalse(json.contains("lastfm_username"))
        assertTrue(json.contains("\"format\":\"classy-settings\""))
        assertTrue(json.contains("\"version\":1"))
    }

    @Test
    fun rejectsFilesThatAreNotBackups() {
        val bad = listOf(
            "not json",
            "{}",
            "{\"format\":\"other\",\"version\":1,\"prefs\":{}}",
            "{\"format\":\"classy-settings\",\"version\":99,\"prefs\":{}}",
            "{\"format\":\"inniclassic-settings\",\"version\":99,\"prefs\":{}}",
            "{\"format\":\"classy-settings\",\"version\":1}",
            "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{\"AppPrefs\":{\"a\":{\"type\":\"int\",\"value\":\"x\"}}}}",
            "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{\"AppPrefs\":{\"a\":{\"type\":\"blob\",\"value\":1}}}}",
            "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{\"AppPrefs\":{\"a\":{\"type\":\"boolean\",\"value\":\"yes\"}}}}"
        )
        for (text in bad) {
            try {
                SettingsBackup.parse(text)
                fail("Accepted: $text")
            } catch (_: SettingsBackup.InvalidBackupException) {
            }
        }
    }

    @Test
    fun parsesLegacyInniclassicBackup() {
        val text = "{\"format\":\"inniclassic-settings\",\"version\":1,\"prefs\":{\"AppPrefs\":{\"volume\":{\"type\":\"int\",\"value\":15}}}}"
        val backup = SettingsBackup.parse(text)
        assertEquals(15, backup.prefs["AppPrefs"]?.get("volume"))
    }

    @Test
    fun ignoresUnknownFilesAndExcludedKeysOnImport() {
        val text = "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{" +
            "\"Y1_LASTFM\":{\"session_key\":{\"type\":\"string\",\"value\":\"s\"}}," +
            "\"AppPrefs\":{\"lastfm_password\":{\"type\":\"string\",\"value\":\"p\"},\"shuffle\":{\"type\":\"boolean\",\"value\":true}}}}"
        val backup = SettingsBackup.parse(text)
        assertEquals(setOf("AppPrefs"), backup.prefs.keys)
        assertEquals(mapOf<String, Any>("shuffle" to true), backup.prefs["AppPrefs"])
    }

    private fun backupWith(file: String, key: String, type: String, value: String): String =
        "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{\"$file\":{" +
            "\"shuffle\":{\"type\":\"boolean\",\"value\":true}," +
            "\"$key\":{\"type\":\"$type\",\"value\":$value}}}}"

    @Test
    fun rejectsValuesOfAnotherTypeThanTheAppReads() {
        val bad = listOf(
            // BoolPref, read at startup (ListEdges.isFade).
            Triple("list_edges_fade", "string", "\"x\""),
            Triple("list_edges_fade", "int", "1"),
            // IntPref.
            Triple("repeat_mode", "boolean", "true"),
            Triple("repeat_mode", "long", "1"),
            // StringPref.
            Triple("app_language", "int", "3"),
            Triple("custom_menu_order", "string_set", "[\"btn_music\"]"),
            // Families: main menu visibility (read at startup), video positions.
            Triple("hide_btn_btn_videos", "string", "\"true\""),
            Triple("video_pos_/storage/sdcard1/Movies/a.mp4", "int", "5"),
        )
        for ((key, type, value) in bad) {
            try {
                SettingsBackup.parse(backupWith("AppPrefs", key, type, value))
                fail("Accepted $key as $type")
            } catch (e: SettingsBackup.InvalidBackupException) {
                assertEquals("Bad type for $key", e.message)
            }
        }
    }

    @Test
    fun rejectedBackupWritesNothing() {
        val target = MapPrefs()
        target.map["list_edges_fade"] = true
        target.map["shuffle"] = false
        try {
            // As SettingsBackup.import does it.
            SettingsBackup.apply(SettingsBackup.parse(backupWith("AppPrefs", "list_edges_fade", "string", "\"x\"")), mapOf("AppPrefs" to target))
            fail("Accepted a string for list_edges_fade")
        } catch (_: SettingsBackup.InvalidBackupException) {
        }
        assertEquals(mapOf<String, Any?>("list_edges_fade" to true, "shuffle" to false), target.map)
    }

    @Test
    fun importsValuesOfTheRightTypeAndKeysTheAppDoesNotKnow() {
        val text = "{\"format\":\"classy-settings\",\"version\":1,\"prefs\":{\"AppPrefs\":{" +
            "\"list_edges_fade\":{\"type\":\"boolean\",\"value\":false}," +
            "\"repeat_mode\":{\"type\":\"int\",\"value\":2}," +
            "\"app_language\":{\"type\":\"string\",\"value\":\"Polski\"}," +
            "\"hide_btn_btn_videos\":{\"type\":\"boolean\",\"value\":true}," +
            "\"video_pos_/a.mp4\":{\"type\":\"long\",\"value\":5}," +
            "\"radio_level\":{\"type\":\"float\",\"value\":0.5}," +
            "\"some_future_key\":{\"type\":\"string\",\"value\":\"x\"}}," +
            // Y1_SETTINGS is not the file that Prefs describes: no check there.
            "\"Y1_SETTINGS\":{\"repeat_mode\":{\"type\":\"string\",\"value\":\"x\"}}}}"
        val target = MapPrefs()
        val music = MapPrefs()
        SettingsBackup.apply(SettingsBackup.parse(text), mapOf("AppPrefs" to target, "Y1_SETTINGS" to music))
        assertEquals(false, target.map["list_edges_fade"])
        assertEquals(2, target.map["repeat_mode"])
        assertEquals("Polski", target.map["app_language"])
        assertEquals(true, target.map["hide_btn_btn_videos"])
        assertEquals(5L, target.map["video_pos_/a.mp4"])
        assertEquals(0.5f, target.map["radio_level"])
        assertEquals("x", target.map["some_future_key"])
        assertEquals("x", music.map["repeat_mode"])
    }

    /** SharedPreferences in memory. */
    private class MapPrefs : SharedPreferences {
        val map = LinkedHashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
        override fun getString(key: String, defValue: String?) = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = map[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int) = map[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as? Boolean ?: defValue
        override fun contains(key: String) = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = MapEditor(map)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}

        private class MapEditor(private val target: MutableMap<String, Any?>) : SharedPreferences.Editor {
            private val puts = LinkedHashMap<String, Any?>()
            private val removes = HashSet<String>()
            private var clear = false
            override fun putString(key: String, value: String?) = apply { puts[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { puts[key] = values?.toMutableSet() }
            override fun putInt(key: String, value: Int) = apply { puts[key] = value }
            override fun putLong(key: String, value: Long) = apply { puts[key] = value }
            override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
            override fun remove(key: String) = apply { removes.add(key) }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                if (clear) target.clear()
                removes.forEach { target.remove(it) }
                target.putAll(puts)
                return true
            }
            override fun apply() { commit() }
        }
    }
}
