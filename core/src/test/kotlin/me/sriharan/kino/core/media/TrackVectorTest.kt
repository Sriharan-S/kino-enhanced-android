package me.sriharan.kino.core.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sriharan.kino.core.ProtocolTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/**
 * The shared track-matching vectors (C-12.18): every file in the main repo's `protocol/track-vectors`, found as the
 * contract tests' examples are (KINO_PROTOCOL_DIR, else a sibling checkout); required in CI. Each case is checked with
 * [TrackMatch], as every client does.
 */
@RunWith(Parameterized::class)
class TrackVectorTest(private val id: String) {
    companion object {
        private const val MISSING = "(missing)"

        fun vectorsDir(): File? = ProtocolTest.protocolDir()?.let { File(it, "track-vectors") }?.takeIf { it.isDirectory }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun vectors(): List<String> =
            vectorsDir()?.listFiles { f -> f.name.endsWith(".json") }.orEmpty().map { it.nameWithoutExtension }.sorted().ifEmpty { listOf(MISSING) }
    }

    private fun choice(e: JsonElement): TrackChoice = TrackMatch.parse(e) ?: error("not a track: $e")

    private fun expectIndex(e: JsonElement): Any? = when {
        e is JsonNull -> null
        e is JsonPrimitive && e.isString -> e.content
        else -> e.jsonPrimitive.int
    }

    private fun got(c: TrackChoice?): Any? = when (c) {
        null -> null
        TrackChoice.Off -> "off"
        is TrackChoice.Track -> c.desc.index
    }

    @Test
    fun replays() {
        if (id == MISSING) {
            if (ProtocolTest.examplesRequired) fail("The shared track vectors weren't found (${ProtocolTest.protocolDir() ?: "no KINO_PROTOCOL_DIR and no sibling kino checkout"}).")
            assumeTrue("The shared track vectors weren't found: check out kino next to this repo, or set KINO_PROTOCOL_DIR.", false)
        }
        val v = Json.parseToJsonElement(File(vectorsDir(), "$id.json").readText()).jsonObject
        assertEquals("kino-track-vector", v["format"]!!.jsonPrimitive.content)
        val tracks = v["tracks"]?.jsonArray?.map { TrackMatch.parseTrack(it) }.orEmpty()
        val cases = v["cases"]!!.jsonArray.map { it.jsonObject }
        for ((n, c) in cases.withIndex()) {
            val what = "$id case ${n + 1}: $c"
            when (val kind = v["kind"]!!.jsonPrimitive.content) {
                "norm" -> {
                    val tag = c["tag"]!!.let { if (it is JsonNull) null else it.jsonPrimitive.content }
                    val expect = c["expect"]!!.let { if (it is JsonNull) null else it.jsonPrimitive.content }
                    assertEquals(what, expect, TrackMatch.norm(tag))
                }
                "label" -> assertEquals(what, c["expect"]!!.jsonPrimitive.content, TrackMatch.label(choice(c["track"]!!)))
                "match" -> assertEquals(what, expectIndex(c["expect"]!!), got(TrackMatch.match(choice(c["want"]!!), tracks)))
                "allowed" -> {
                    val set = TrackMatch.allowedSet(c["allowed"]!!.jsonArray.map(::choice), tracks)
                    val e = c["expect"]!!
                    if (e is JsonNull) {
                        assertEquals(what, null, set)
                    } else {
                        val o = e as JsonObject
                        assertEquals(what, o["indexes"]!!.jsonArray.map { it.jsonPrimitive.int }.toSet(), set?.indexes)
                        assertEquals(what, o["off"]!!.jsonPrimitive.boolean, set?.off)
                    }
                }
                else -> fail("$id: unknown kind $kind")
            }
        }
    }
}
