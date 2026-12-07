package me.sriharan.kino.core

import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEndTest {
    @Test
    fun every_ending_has_a_readable_reason() {
        for ((reason, expected) in listOf(
            "couldn't reconnect (No such host is known.)" to "couldn't be restored",
            "replaced by a newer connection" to "somewhere else",
            "closed" to "has closed",
            "not_found" to "has closed",
            "kicked" to "removed",
            "banned" to "banned",
            "full" to "full",
            "update_required" to "too old",
            "socket error" to "(socket error)",
        )) assertTrue(reason, SessionEnd.describe(reason).contains(expected))
    }

    @Test
    fun diagnostics_never_show_names_chat_text_or_secrets() {
        val line = Diag.short(
            buildJsonObject {
                putJsonArray("viewers") { addJsonObject { put("id", "v1"); put("name", "Alice") } }
                putJsonObject("ready") { put("by", "Bob") }
                putJsonArray("chat") {
                    addJsonObject {
                        put("from", "v1")
                        put("text", "hello")
                        putJsonObject("gif") { put("url", "https://i.giphy.com/a.gif"); put("title", "Cat") }
                    }
                }
                putJsonObject("sub") { put("fromName", "Carol"); put("fileName", "movie.srt") }
                putJsonObject("auth") { put("token", "t"); put("password", "p"); put("claim", "c") }
            },
            1000,
        )
        for (secret in listOf("Alice", "Bob", "hello", "Cat", "Carol", "movie.srt", "\"t\"", "\"p\"", "\"c\""))
            assertFalse(secret, line.contains(secret))
        assertTrue(line.contains("\"id\":\"v1\""))
    }

    @Test
    fun diagnostics_replace_file_names_and_keep_the_newest_entries() {
        assertEquals(
            "{\"item\":{\"kind\":\"local\",\"name\":\"…\",\"duration\":12}}",
            Diag.short(buildJsonObject { putJsonObject("item") { put("kind", "local"); put("name", "My holiday.mkv"); put("duration", 12) } }),
        )
        Diag.clear()
        for (i in 0 until Diag.MAX + 5) Diag.add("test", "entry $i")
        assertEquals(Diag.MAX, Diag.count)
        val text = Diag.text(listOf("header"))
        assertTrue(text.startsWith("# header"))
        val lines = text.split('\n').map { it.trimEnd('\r') }
        assertFalse(lines.any { it.endsWith(" entry 4") }) // the oldest were dropped
        assertTrue(lines.any { it.endsWith(" entry ${Diag.MAX + 4}") })
        Diag.clear()
    }
}
