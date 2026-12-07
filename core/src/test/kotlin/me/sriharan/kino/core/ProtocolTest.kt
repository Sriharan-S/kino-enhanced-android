package me.sriharan.kino.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.sriharan.kino.core.identity.DeviceIdentity
import me.sriharan.kino.core.net.ScreenConnection
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ServerMessage
import me.sriharan.kino.core.protocol.ViewerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ProtocolTest {
    companion object {
        /**
         * The main repo's protocol folder: KINO_PROTOCOL_DIR, else `../kino/protocol` (or `../kino-enhanced/protocol`)
         * next to this repo's root. Null when neither is there.
         */
        fun protocolDir(): File? {
            val env = System.getenv("KINO_PROTOCOL_DIR")
            if (!env.isNullOrBlank()) return File(env) // Gradle passes "" when it is unset

            var dir: File? = File(System.getProperty("user.dir")).absoluteFile
            while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
            val parent = dir?.parentFile ?: return null
            return listOf("kino", "kino-enhanced").map { File(parent, "$it/protocol") }.firstOrNull { it.isDirectory }
        }

        /** Needs the main repo's protocol examples: skipped (not passed) when they can't be found. */
        fun examples(side: String): File {
            val dir = protocolDir()?.let { File(it, "examples/$side") }
            assumeTrue(
                "The protocol examples weren't found: check out kino next to this repo, or set KINO_PROTOCOL_DIR.",
                dir != null && dir.isDirectory,
            )
            return dir!!
        }

        private fun withoutNulls(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.filterValues { it !is JsonNull }.mapValues { withoutNulls(it.value) })
            is JsonArray -> JsonArray(e.map(::withoutNulls))
            else -> e
        }
    }

    @Test
    fun parses_all_canonical_server_examples() {
        val files = examples("server").listFiles { f -> f.extension == "json" }!!
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val msg = ServerMessage.parse(f.readText())
            assertFalse(f.name, msg is ServerMessage.Unknown)
        }
    }

    /**
     * Not in the Windows tests: outgoing frames are built as the examples are (`{type, data}`, data `{}` when empty).
     * Nulls are left out, as the Windows client does (an example may spell one out, e.g. a link's unknown duration).
     */
    @Test
    fun client_examples_encode_as_written() {
        val files = examples("client").listFiles { f -> f.extension == "json" }!!
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val example = ProtocolInfo.json.parseToJsonElement(f.readText()).jsonObject
            val type = example["type"]!!.jsonPrimitive.content
            assertEquals(f.name, type, f.name.removeSuffix(".json"))
            val frame = ScreenConnection.encode(type, example["data"])
            assertEquals(f.name, withoutNulls(example), ProtocolInfo.json.parseToJsonElement(frame))
        }
    }

    /** Not in the Windows tests: the anonymous objects there leave nulls out (WhenWritingNull); so does encode. */
    @Test
    fun outgoing_nulls_are_left_out_and_empty_data_is_an_object() {
        assertEquals("""{"type":"play","data":{}}""", ScreenConnection.encode("play", null))
        val hello = ScreenConnection.encode("hello", buildJsonObject {
            put("protocol", ProtocolInfo.VERSION)
            put("name", "Al")
            put("password", JsonNull)
        })
        assertEquals("""{"type":"hello","data":{"protocol":1,"name":"Al"}}""", hello)
    }

    @Test
    fun welcome_fields_round_trip() {
        val json = """
            {"type":"welcome","data":{"self":{"id":"a","name":"Al","device":"windows","isHost":true,"rtt":null,"buffering":false},
             "screen":{"code":"7K3QXM","name":"M","visibility":"public","maxViewers":10,"showDevices":true},
             "viewers":[],"item":null,"anchor":{"itemId":null,"state":"paused","position":0,"rate":1,"at":5,"seq":0},"serverTime":9}}
        """
        val w = (ServerMessage.parse(json) as ServerMessage.WelcomeMsg).data
        assertTrue(w.self.isHost)
        assertEquals("7K3QXM", w.screen.code)
        assertFalse(w.anchor.isPlaying)
    }

    @Test
    fun viewer_roles_and_permissions_parse() {
        val json = """
            {"type":"viewers","data":[{"id":"0f9e8d7c6b5a","name":"Bob","device":null,"isHost":false,"rtt":120,"buffering":false,
              "roles":["r1"],"coHost":2,"actingHost":true,"muted":true,"allow":["playback.skip"],"deny":["chat.gif"],
              "permissions":["playback.toggle","chat.send"]}]}
        """
        val v = (ServerMessage.parse(json) as ServerMessage.ViewersMsg).data.single()
        assertEquals(listOf("r1"), v.roles)
        assertEquals(2, v.coHost)
        assertTrue(v.actingHost && v.muted && v.isTimelineAuthority)
        assertTrue(v.can(Permissions.PLAYBACK_TOGGLE))
        assertFalse(v.can(Permissions.PLAYBACK_SEEK))
        assertEquals(listOf("chat.gif"), v.deny)
    }

    @Test
    fun viewers_from_an_older_theatre_still_parse() {
        val v = (ServerMessage.parse(
            """{"type":"viewers","data":[{"id":"a","name":"A","device":"web","isHost":true,"rtt":null,"buffering":false}]}"""
        ) as ServerMessage.ViewersMsg).data.single()
        assertTrue(v.permissions.isEmpty())
        assertNull(v.coHost)
    }

    @Test
    fun rank_matches_the_theatre() {
        val roles = listOf(
            Role("cohost", "Co-host", null, 900, emptyList(), true),
            Role("viewer", "Viewer", null, 0, emptyList(), true),
            Role("r1", "DJ", null, 5, emptyList(), false),
            Role("r2", "Mod", null, 10, emptyList(), false),
        )
        fun v(host: Boolean = false, coHost: Int? = null, acting: Boolean = false, vararg r: String) =
            ViewerInfo("x", "x", null, host, null, false, coHost = coHost, actingHost = acting, roles = r.toList())

        assertEquals(1000, Permissions.rankOf(v(host = true), roles))
        assertEquals(900, Permissions.rankOf(v(coHost = 1), roles))
        assertEquals(900, Permissions.rankOf(v(acting = true), roles))
        assertEquals(10, Permissions.rankOf(v(r = arrayOf("r1", "r2")), roles))
        assertEquals(0, Permissions.rankOf(v(r = arrayOf("gone")), roles))
    }

    @Test
    fun unknown_types_are_tolerated() {
        assertTrue(ServerMessage.parse("""{"type":"future.thing","data":{"x":1}}""") is ServerMessage.Unknown)
    }

    @Test
    fun tokens_are_stable_per_screen_and_differ_across_screens() {
        val id = DeviceIdentity.fromSecret(ByteArray(32))
        assertEquals(id.tokenFor("screen-a"), id.tokenFor("screen-a"))
        assertNotEquals(id.tokenFor("screen-a"), id.tokenFor("screen-b"))
        assertTrue(Regex("^[0-9a-f]{64}$").matches(id.tokenFor("screen-a")))
    }

    @Test
    fun token_matches_theatre_side_hmac() {
        // Same derivation as protocol §3 / theatre smoke test: hex(HMAC-SHA256(secret, screenId)).
        val secret = ByteArray(32) { it.toByte() }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }
        val expected = mac.doFinal("abc".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, DeviceIdentity.fromSecret(secret).tokenFor("abc"))
    }
}
