package me.sriharan.kino.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.sriharan.kino.core.ProtocolTest
import me.sriharan.kino.core.protocol.Anchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

/**
 * The shared sync test vectors (C-11.22): every file in the main repo's `protocol/sync-vectors`, replayed against this
 * engine, every step's outputs compared (format and rules: `protocol/sync-vectors/README.md`). Found as the contract
 * tests' examples are (KINO_PROTOCOL_DIR, else a sibling checkout); required in CI.
 */
@RunWith(Parameterized::class)
class SyncVectorTest(private val id: String) {
    companion object {
        private val KINDS = listOf("engine", "clock", "status", "anchor")
        private const val MISSING = "(missing)"

        fun vectorsDir(): File? = ProtocolTest.protocolDir()?.let { File(it, "sync-vectors") }?.takeIf { it.isDirectory }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun vectors(): List<String> {
            val dir = vectorsDir() ?: return listOf(MISSING)
            val ids = KINDS.flatMap { kind ->
                File(dir, kind).listFiles { f -> f.name.endsWith(".json") }.orEmpty().map { "$kind/${it.nameWithoutExtension}" }.sorted()
            }
            return ids.ifEmpty { listOf(MISSING) }
        }
    }

    @Test
    fun replays() {
        if (id == MISSING) {
            if (ProtocolTest.examplesRequired) fail("The shared sync vectors weren't found (${ProtocolTest.protocolDir() ?: "no KINO_PROTOCOL_DIR and no sibling kino checkout"}).")
            assumeTrue("The shared sync vectors weren't found: check out kino next to this repo, or set KINO_PROTOCOL_DIR.", false)
        }
        val v = Json.parseToJsonElement(File(vectorsDir(), "$id.json").readText()).jsonObject
        assertEquals(id, v.str("id"))
        val tol = v.getValue("tolerance").jsonPrimitive.double
        assertTrue(tol > 0)
        val steps = v.getValue("steps").jsonArray.map { it.jsonObject }
        val outputs = when (val kind = v.str("kind")) {
            "engine" -> runEngine(v, steps)
            "clock" -> runClock(steps)
            "status" -> runStatus(steps)
            "anchor" -> runAnchor(steps)
            else -> error("unknown kind $kind")
        }
        steps.forEachIndexed { i, s ->
            val what = s["do"]?.jsonPrimitive?.content ?: "update" // status steps have no "do"
            if (what in setOf("startLead", "play", "pause", "seek", "load")) return@forEachIndexed // the theatre's
            val expect = s["expect"]
            val d = if (expect != null) differs(outputs[i], expect, tol, "") else if (outputs[i] == null) null else "unexpected output"
            val at = s["t"]?.let { " at t=${it.jsonPrimitive.double}" } ?: ""
            assertTrue("$id step $i ($what$at): $d", d == null)
        }
    }

    // ---- Comparison: numbers within the tolerance, NaN as null, everything else exactly ----------------------------------

    private fun differs(actual: Any?, expected: JsonElement, tol: Double, path: String): String? = when (expected) {
        is JsonNull -> if (actual == null || (actual is Double && actual.isNaN())) null else "$path: expected null, got ${show(actual)}"
        is JsonPrimitive -> when {
            expected.isString -> if (actual == expected.content) null else "$path: expected $expected, got ${show(actual)}"
            expected.booleanOrNull != null -> if (actual == expected.boolean) null else "$path: expected $expected, got ${show(actual)}"
            else -> if (actual is Double && abs(actual - expected.double) <= tol) null else "$path: expected $expected, got ${show(actual)}"
        }
        is JsonArray -> if (actual !is List<*> || actual.size != expected.size) "$path: expected $expected, got ${show(actual)}"
        else expected.indices.firstNotNullOfOrNull { i -> differs(actual[i], expected[i], tol, "$path[$i]")?.let { "$it (in ${show(actual)})" } }
        is JsonObject -> if (actual !is Map<*, *>) "$path: expected an object, got ${show(actual)}"
        else actual.keys.firstOrNull { k -> k !is String || !expected.containsKey(k) }?.let { "$path.$it: unexpected (${show(actual[it])})" }
            ?: expected.entries.firstNotNullOfOrNull { (k, e) ->
                if (!actual.containsKey(k)) "$path.$k: missing" else differs(actual[k], e, tol, "$path.$k")
            }
    }

    private fun show(o: Any?): String = when (o) {
        null -> "null"
        is String -> "\"$o\""
        is List<*> -> o.joinToString(",", "[", "]") { show(it) }
        is Map<*, *> -> o.entries.joinToString(",", "{", "}") { "${it.key}:${show(it.value)}" }
        else -> o.toString()
    }

    // ---- Engine ----------------------------------------------------------------------------------------------------------

    private class FakePlayer(p: JsonObject) : Playback {
        override var position: Double? = num(p.getValue("position"))
        override var mediaDuration: Double? = num(p.getValue("duration"))
        private var paused: Boolean = p.getValue("paused").jsonPrimitive.boolean // not isPaused: setPaused() would clash
        override val isPaused: Boolean get() = paused
        override var isBuffering: Boolean = p.getValue("buffering").jsonPrimitive.boolean
        var commands = mutableListOf<Any?>()

        fun apply(p: JsonObject) {
            p["position"]?.let { position = num(it) }
            p["duration"]?.let { mediaDuration = num(it) }
            p["paused"]?.let { paused = it.jsonPrimitive.boolean }
            p["buffering"]?.let { isBuffering = it.jsonPrimitive.boolean }
        }

        override fun setPaused(paused: Boolean) {
            commands.add(mapOf("setPaused" to paused))
            this.paused = paused
        }

        override fun seek(seconds: Double) {
            commands.add(mapOf("seek" to seconds))
            position = seconds
        }

        override fun setSpeed(speed: Double) {
            commands.add(mapOf("setSpeed" to speed))
        }
    }

    private fun settingsFor(name: String, overrides: JsonObject?): SyncSettings {
        var s = when (name) {
            "default" -> SyncSettings.Default
            "youtube" -> SyncSettings.YouTube
            else -> error("unknown settings $name")
        }
        // Without overrides, the shared instance: switching to it again is a no-op, as in the app.
        for ((k, value) in overrides ?: return s) {
            val x = value.jsonPrimitive.double
            s = when (k) {
                "enterCorrection" -> s.copy(enterCorrection = x)
                "exitCorrection" -> s.copy(exitCorrection = x)
                "hardSeek" -> s.copy(hardSeek = x)
                "pausedSeekTolerance" -> s.copy(pausedSeekTolerance = x)
                "initialSeekLatency" -> s.copy(initialSeekLatency = x)
                "maxDeviation" -> s.copy(maxDeviation = x)
                "slewPerSecond" -> s.copy(slewPerSecond = x)
                "gain" -> s.copy(gain = x)
                "minRateStep" -> s.copy(minRateStep = x)
                "driftWindow" -> s.copy(driftWindow = x.toInt())
                "tickMs" -> s.copy(tick = x.milliseconds)
                "settleMs" -> s.copy(settle = x.milliseconds)
                "minHardSeekIntervalMs" -> s.copy(minHardSeekInterval = x.milliseconds)
                "stuckSeekMs" -> s.copy(stuckSeekMs = x)
                else -> error("unknown setting $k")
            }
        }
        return s
    }

    private fun applySet(engine: SyncEngine, set: JsonObject) {
        for ((k, value) in set) {
            when (k) {
                "settings" -> engine.settings = settingsFor(value.jsonPrimitive.content, set["overrides"]?.jsonObject)
                "overrides" -> Unit
                "enabled" -> engine.enabled = value.jsonPrimitive.boolean
                "requireLoadedItem" -> engine.requireLoadedItem = value.jsonPrimitive.boolean
                "loadedItemId" -> engine.loadedItemId = if (value is JsonNull) null else value.jsonPrimitive.content
                "personalOffsetMs" -> engine.personalOffsetMs = value.jsonPrimitive.double
                else -> error("unknown engine field $k")
            }
        }
    }

    private fun runEngine(v: JsonObject, steps: List<JsonObject>): List<Any?> {
        val player = FakePlayer(v.getValue("player").jsonObject)
        var t = 0.0
        var theatre = 0.0
        val pending = mutableListOf<() -> Unit>()
        val engine = SyncEngine(player, { theatre }, { t }, settingsFor(v.str("settings"), v["overrides"]?.jsonObject)) { delay, action ->
            player.commands.add(mapOf("schedule" to delay))
            pending.add(action)
        }
        applySet(engine, v.getValue("engine").jsonObject)
        return steps.map { s ->
            t = s.getValue("t").jsonPrimitive.double
            theatre = s.getValue("theatre").jsonPrimitive.double
            s["player"]?.let { player.apply(it.jsonObject) }
            player.commands = mutableListOf()
            when (val what = s.str("do")) {
                "anchor" -> engine.applyAnchor(anchorFrom(s.getValue("anchor").jsonObject))
                "tick" -> engine.tick(s.getValue("dt").jsonPrimitive.double)
                "set" -> applySet(engine, s.getValue("set").jsonObject)
                "fire" -> pending.toList().also { pending.clear() }.forEach { it() }
                else -> error("unknown step $what")
            }
            val st = engine.status
            if (s.str("do") == "fire") mapOf("commands" to player.commands)
            else mapOf("zone" to zoneName(st.zone), "drift" to st.drift, "rate" to st.rate, "seekLatency" to st.seekLatency, "commands" to player.commands)
        }
    }

    // ---- Clock, status, anchor --------------------------------------------------------------------------------------------

    private fun runClock(steps: List<JsonObject>): List<Any?> {
        val clock = ClockSync { 0.0 }
        return steps.map { s ->
            fun d(k: String) = s.getValue(k).jsonPrimitive.double
            when (val what = s.str("do")) {
                "sample" -> clock.addSample(d("t0"), d("ts"), d("t1")).let { null }
                "commit" -> clock.commit().let { ok -> mapOf("ok" to ok, "offset" to clock.offset, "rttMs" to clock.rttMs, "isSynced" to clock.isSynced) }
                "pending" -> mapOf("pendingRttMs" to clock.pendingRttMs)
                "discard" -> clock.discardSamples().let { null }
                "rttJumped" -> ClockSync.rttJumped(d("round"), s.getValue("committed").jsonPrimitive.doubleOrNull ?: Double.NaN)
                else -> error("unknown clock step $what")
            }
        }
    }

    private fun runStatus(steps: List<JsonObject>): List<Any?> {
        val r = StatusReporter()
        return steps.map { s ->
            val zone = zoneFrom(s.str("zone"))
            val mismatch = s.getValue("mismatch").jsonPrimitive.boolean
            val now = s.getValue("now").jsonPrimitive.double
            val drift = s["drift"]?.jsonPrimitive?.double
            if (drift != null) r.update(zone, mismatch, now, drift) else r.update(zone, mismatch, now)
        }
    }

    /** Clients run expectedAt; the other anchor steps are the theatre's (protocol/sync-vectors/theatre.mjs). */
    private fun runAnchor(steps: List<JsonObject>): List<Any?> = steps.map { s ->
        if (s.str("do") == "expectedAt") anchorFrom(s.getValue("anchor").jsonObject).expectedAt(s.getValue("now").jsonPrimitive.double) else null
    }

    // ---- Helpers -------------------------------------------------------------------------------------------------------------

    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    private fun anchorFrom(a: JsonObject) = Anchor(
        itemId = a["itemId"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
        state = a.str("state"),
        position = a.getValue("position").jsonPrimitive.double,
        rate = a.getValue("rate").jsonPrimitive.double,
        at = a.getValue("at").jsonPrimitive.double,
        seq = a.getValue("seq").jsonPrimitive.long,
    )

    /** The web's zone names: the enum name with its first letter lower-cased. */
    private fun zoneName(z: SyncZone) = z.name.replaceFirstChar { it.lowercaseChar() }

    private fun zoneFrom(name: String) = SyncZone.valueOf(name.replaceFirstChar { it.uppercaseChar() })
}

/** A number, null, or the string "NaN". */
private fun num(e: JsonElement): Double? = when {
    e is JsonNull -> null
    e.jsonPrimitive.isString && e.jsonPrimitive.content == "NaN" -> Double.NaN
    else -> e.jsonPrimitive.double
}
