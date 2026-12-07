package me.sriharan.kino.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sriharan.kino.core.net.ScreenConnection
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenSessionTest {
    // From the Windows SubtitleTests (the rest of that class is the player's subtitle style, not ported here).
    @Test
    fun subtitle_formats_come_from_the_extension() {
        for ((path, format) in listOf(
            "C:\\subs\\EP 01.en.SRT" to "srt",
            "x.vtt" to "vtt",
            "x.ass" to "ass",
            "x.txt" to null,
        )) assertEquals(path, format, ScreenSession.subtitleFormatOf(path))
    }

    // Not in the Windows tests: roles.update sends an explicit null colour (it clears the colour; a missing one keeps it),
    // as System.Text.Json writes a dictionary's null values; nested objects still leave nulls out.
    @Test
    fun roles_update_keeps_an_explicit_null_colour() {
        val data = JsonObject(
            mapOf(
                "id" to JsonPrimitive("r1"),
                "permissions" to JsonArray(listOf(JsonPrimitive("chat.send"))),
                "colour" to JsonNull,
                "nested" to JsonObject(mapOf("x" to JsonNull)),
            )
        )
        assertEquals(
            """{"type":"roles.update","data":{"id":"r1","permissions":["chat.send"],"colour":null,"nested":{}}}""",
            ScreenConnection.encode("roles.update", data, keepNulls = true),
        )
        assertEquals(
            """{"type":"roles.update","data":{"id":"r1","permissions":["chat.send"],"nested":{}}}""",
            ScreenConnection.encode("roles.update", data),
        )
    }
}
