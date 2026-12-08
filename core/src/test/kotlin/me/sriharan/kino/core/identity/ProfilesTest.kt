package me.sriharan.kino.core.identity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProfilesTest {
    @Test
    fun names_are_trimmed_lower_cased_and_checked() {
        assertEquals("2", Profiles.clean(" 2 "))
        assertEquals("phone-b", Profiles.clean("Phone-B"))
        assertEquals("test_1", Profiles.clean("test_1"))
        assertEquals("a".repeat(24), Profiles.clean("a".repeat(24)))
        for (bad in listOf(null, "", "   ", "a".repeat(25), "-x", "_x", "a b", "a/b", "..", "a.b", "é")) {
            assertNull(bad, Profiles.clean(bad))
        }
    }

    @Test
    fun the_default_profile_keeps_the_old_places() {
        val files = File("files")
        assertEquals(files, Profiles.folder(files, Profiles.DEFAULT))
        assertEquals(File(File(files, "profiles"), "2"), Profiles.folder(files, "2"))
        assertEquals("kino", Profiles.storeName("kino", Profiles.DEFAULT))
        assertEquals("kino_chat.2", Profiles.storeName("kino_chat", "2"))
    }

    @Test
    fun labels_and_titles() {
        assertEquals("Default", Profiles.label(Profiles.DEFAULT))
        assertEquals("2", Profiles.label("2"))
        assertEquals("Kino", Profiles.title(Profiles.DEFAULT))
        assertEquals("Kino — 2", Profiles.title("2"))
    }

    @Test
    fun the_list_starts_with_the_default_and_has_no_repeats() {
        assertEquals(listOf("default", "2", "test"), Profiles.list(listOf("2", "test", "2", "Bad name"), "test"))
        assertEquals(listOf("default", "new"), Profiles.list(emptyList(), "new"))
    }

    @Test
    fun each_profile_is_a_different_viewer() {
        val files = Files.createTempDirectory("kino-profiles").toFile()
        try {
            val a = DeviceIdentity.loadOrCreate(Profiles.folder(files, Profiles.DEFAULT))
            val b = DeviceIdentity.loadOrCreate(Profiles.folder(files, "2"))
            assertNotEquals(a.tokenFor("screen-1"), b.tokenFor("screen-1"))
            // Each keeps its own secret.
            assertEquals(a.tokenFor("screen-1"), DeviceIdentity.loadOrCreate(Profiles.folder(files, Profiles.DEFAULT)).tokenFor("screen-1"))
            assertEquals(b.tokenFor("screen-1"), DeviceIdentity.loadOrCreate(Profiles.folder(files, "2")).tokenFor("screen-1"))
        } finally {
            files.deleteRecursively()
        }
    }
}
