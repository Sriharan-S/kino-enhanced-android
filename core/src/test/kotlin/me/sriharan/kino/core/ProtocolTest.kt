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
import kotlinx.serialization.json.encodeToJsonElement
import me.sriharan.kino.core.protocol.LobbyResponse
import me.sriharan.kino.core.protocol.Permissions
import me.sriharan.kino.core.protocol.TheatreInfo
import me.sriharan.kino.core.protocol.ProtocolInfo
import me.sriharan.kino.core.protocol.Role
import me.sriharan.kino.core.protocol.ServerMessage
import me.sriharan.kino.core.protocol.ViewerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

        /**
         * In CI (the `CI` variable, set by GitHub Actions) or with KINO_PROTOCOL_DIR set, the examples are required: a
         * missing folder fails the contract tests instead of skipping them (as Windows' ContractFact).
         */
        val examplesRequired: Boolean
            get() = !System.getenv("CI").isNullOrBlank() || !System.getenv("KINO_PROTOCOL_DIR").isNullOrBlank()

        /**
         * Needs the main repo's protocol examples. On a developer's machine without them the test is skipped (not
         * passed); in CI or with KINO_PROTOCOL_DIR it fails.
         */
        fun examples(side: String): File {
            val dir = protocolDir()?.let { File(it, "examples/$side") }
            val found = dir != null && dir.isDirectory
            if (!found && examplesRequired) fail("The protocol's $side examples weren't found (${dir ?: "no KINO_PROTOCOL_DIR and no sibling kino checkout"}).")
            assumeTrue("The protocol examples weren't found: check out kino next to this repo, or set KINO_PROTOCOL_DIR.", found)
            return dir!!
        }

        /** Client messages Android doesn't send, and why (as Windows' and the web's contract tests list them). */
        val NOT_SENT = mapOf(
            "buffering" to "the older form of status; Android sends status: buffering",
            "reanchor" to "the theatre ignores it since one timeline (C-11.15); nobody re-anchors",
            "item.tracks" to "tracks for everyone (C-12.17, C-12.19) are not built on Android yet",
        )

        /** This repo's root (where settings.gradle.kts is). */
        private fun repoRoot(): File? {
            var dir: File? = File(System.getProperty("user.dir")).absoluteFile
            while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
            return dir
        }

        /**
         * Every key the example has (with a value) is one the parsed message has again when written out, at every
         * level: a field Android's types don't know would be dropped, and fail here.
         */
        fun assertUnderstood(where: String, example: JsonElement, parsed: JsonElement?) {
            when (example) {
                is JsonObject -> {
                    assertTrue("$where: expected an object", parsed is JsonObject)
                    for ((k, v) in example) {
                        if (v is JsonNull) continue
                        val back = (parsed as JsonObject)[k]
                        assertTrue("$where.$k isn't understood by Android's types", back != null)
                        assertUnderstood("$where.$k", v, back)
                    }
                }
                is JsonArray -> {
                    assertTrue("$where: expected an array", parsed is JsonArray)
                    example.forEachIndexed { i, v -> assertUnderstood("$where[$i]", v, (parsed as JsonArray).getOrNull(i)) }
                }
                else -> Unit
            }
        }

        /** A parsed message's data written back out, for [assertUnderstood]. */
        fun dataOf(msg: ServerMessage): JsonElement? {
            val j = ProtocolInfo.json
            return when (msg) {
                is ServerMessage.WelcomeMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.PongMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.AnchorMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ItemMsg -> msg.data?.let { j.encodeToJsonElement(it) } ?: JsonNull
                is ServerMessage.ViewersMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.RolesMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.CoHostsMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ScreenMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.PlaylistMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ChatMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ReactMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.SubsMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.ReadyMsg -> msg.data?.let { j.encodeToJsonElement(it) } ?: JsonNull
                is ServerMessage.HoldMsg -> msg.data?.let { j.encodeToJsonElement(it) } ?: JsonNull
                is ServerMessage.ErrorMsg -> j.encodeToJsonElement(msg.data)
                is ServerMessage.Unknown -> null
            }
        }

        private fun withoutNulls(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.filterValues { it !is JsonNull }.mapValues { withoutNulls(it.value) })
            is JsonArray -> JsonArray(e.map(::withoutNulls))
            else -> e
        }
    }

    /** Every server example parses as its type, and every field in it is one Android's types keep (C-2.3). */
    @Test
    fun parses_all_canonical_server_examples() {
        val files = examples("server").listFiles { f -> f.extension == "json" }!!
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val msg = ServerMessage.parse(f.readText())
            assertFalse(f.name, msg is ServerMessage.Unknown)
            val example = ProtocolInfo.json.parseToJsonElement(f.readText()).jsonObject
            assertEquals(f.name, f.name.removeSuffix(".json"), example["type"]!!.jsonPrimitive.content)
            assertUnderstood(f.name.removeSuffix(".json"), example["data"] ?: JsonNull, dataOf(msg))
        }
    }

    /**
     * Every client message in the spec is one Android sends (found in ScreenSession.kt as `send("type"`), or is listed
     * in [NOT_SENT]; nothing listed there is sent; and nothing is sent that has no example (C-2.3, as Windows).
     */
    @Test
    fun sends_every_client_message_in_the_spec() {
        val root = repoRoot()
        assertTrue("this repo's root wasn't found", root != null)
        val source = File(root, "core/src/main/kotlin/me/sriharan/kino/core/ScreenSession.kt").readText()
        val sent = Regex("""send\(\s*"([a-z.]+)"""").findAll(source).map { it.groupValues[1] }.toSet()
        assertTrue("no sends found in ScreenSession.kt", sent.size > 10)

        val types = examples("client").listFiles { f -> f.extension == "json" }!!.map { f ->
            val example = ProtocolInfo.json.parseToJsonElement(f.readText()).jsonObject
            val type = example["type"]!!.jsonPrimitive.content
            assertEquals(f.name, f.name.removeSuffix(".json"), type)
            example["data"]?.let { assertTrue("${f.name}: data must be an object", it is JsonObject) }
            type
        }.toSet()
        assertEquals("client messages in the spec that Android neither sends nor lists as not sent", emptyList<String>(), types.filter { it !in sent && it !in NOT_SENT }.sorted())
        assertEquals("listed as not sent, but sent", emptyList<String>(), NOT_SENT.keys.filter { it in sent }.sorted())
        assertEquals("sent, but not in the spec", emptyList<String>(), sent.filter { it !in types }.sorted())
    }

    @Test
    fun features_and_now_playing_parse_and_default_on_older_theatres() {
        val w = (ServerMessage.parse(
            """
            {"type":"welcome","data":{"self":{"id":"a","name":"Al","device":"windows","isHost":true,"rtt":null,"buffering":false},
             "screen":{"code":"7K3QXM","name":"M","visibility":"public","maxViewers":10,"showDevices":true,"showNowPlaying":false},
             "viewers":[],"item":null,"anchor":{"itemId":null,"state":"paused","position":0,"rate":1,"at":5,"seq":0},"serverTime":9,
             "features":["name.set","lobby.nowPlaying","invite.permission"]}}
            """,
        ) as ServerMessage.WelcomeMsg).data
        assertTrue(ProtocolInfo.Features.NAME_SET in w.features)
        assertTrue(ProtocolInfo.Features.INVITE_PERMISSION in w.features)
        assertEquals(false, w.screen.showNowPlaying)

        // An older theatre: no features, no showNowPlaying (the setting isn't offered).
        val old = (ServerMessage.parse(
            """
            {"type":"welcome","data":{"self":{"id":"a","name":"Al","device":"windows","isHost":true,"rtt":null,"buffering":false},
             "screen":{"code":"7K3QXM","name":"M","visibility":"public","maxViewers":10,"showDevices":true},
             "viewers":[],"item":null,"anchor":{"itemId":null,"state":"paused","position":0,"rate":1,"at":5,"seq":0},"serverTime":9}}
            """,
        ) as ServerMessage.WelcomeMsg).data
        assertTrue(old.features.isEmpty())
        assertNull(old.screen.showNowPlaying)

        val info = ProtocolInfo.json.decodeFromString<TheatreInfo>("""{"id":"a","name":"A","protocol":1,"minProtocol":1,"status":"ok","time":1,"features":["name.set"]}""")
        assertEquals(listOf("name.set"), info.features)
        val oldInfo = ProtocolInfo.json.decodeFromString<TheatreInfo>("""{"id":"a","name":"A","protocol":1,"minProtocol":1,"status":"ok","time":1}""")
        assertTrue(oldInfo.features.isEmpty())

        val lobby = ProtocolInfo.json.decodeFromString<LobbyResponse>(
            """{"theatre":{"id":"a","name":"A"},"screens":[{"code":"7K3QXM","name":"M","visibility":"public","viewers":1,"maxViewers":10,"host":"Al","nowPlaying":"Film.mkv"},
               {"code":"Q2W8ZR","name":"N","visibility":"private","viewers":1,"maxViewers":10,"host":"Bo","nowPlaying":null},
               {"code":"M4P9TA","name":"O","visibility":"public","viewers":1,"maxViewers":10,"host":"Cy"}]}""",
        )
        assertEquals(listOf("Film.mkv", null, null), lobby.screens.map { it.nowPlaying })
    }

    /** The theatre's `cleanName` (protocol.ts), as Windows' tests check it. */
    @Test
    fun names_are_cleaned_as_the_theatre_does() {
        val cases = listOf(
            "  Al   Smith " to "Al Smith",
            "a\tb\nc" to "abc", // control characters go first, as on the theatre
            "x\u0007y" to "xy",
            "a\u00a0\u2003b" to "a b", // JavaScript's \s covers the Unicode spaces
            "   " to null,
            "" to null,
            "0123456789012345678901234567890123456789" to "01234567890123456789012345678901",
            "0123456789012345678901234567890 x" to "0123456789012345678901234567890", // cut, then trimmed again
            ("a".repeat(31) + "😀") to "a".repeat(31), // never half a surrogate pair
        )
        for ((raw, expected) in cases) assertEquals(raw, expected, ScreenSession.cleanName(raw))
        assertNull(ScreenSession.cleanName(null))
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
