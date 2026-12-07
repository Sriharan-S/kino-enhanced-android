package me.sriharan.kino.core.sync

import kotlin.math.max
import kotlin.math.min

/** Deterministic player model driven by simulated time. Seeks take [seekLatency] to resume. */
internal class SimPlayer : Playback {
    private var frozenUntil = Double.NEGATIVE_INFINITY

    var pos: Double = 0.0

    @set:JvmName("assignSpeed")
    var speed: Double = 1.0
        private set

    @set:JvmName("assignPaused")
    var paused: Boolean = true
    var buffering: Boolean = false
    var seekLatency: Double = 0.2
    var seeks: Int = 0
        private set
    var nowSeconds: Double = 0.0
        private set
    val speedHistory: MutableList<Double> = mutableListOf()

    override val position: Double? get() = pos
    var length: Double? = null
    override val mediaDuration: Double? get() = length
    override val isPaused: Boolean get() = paused
    override val isBuffering: Boolean get() = buffering

    override fun setPaused(paused: Boolean) {
        this.paused = paused
    }

    override fun seek(seconds: Double) {
        pos = seconds
        seeks++
        frozenUntil = nowSeconds + seekLatency
    }

    override fun setSpeed(speed: Double) {
        this.speed = speed
        speedHistory.add(speed)
    }

    fun advance(dt: Double) {
        val start = nowSeconds
        nowSeconds += dt
        if (paused || buffering) return
        val playable = max(0.0, nowSeconds - max(start, frozenUntil))
        pos += speed * min(dt, playable)
        val len = length
        if (len != null && pos >= len) { // keep-open: stop on the last frame
            pos = len
            paused = true
        }
    }
}

/** Runs an engine against a [SimPlayer] with a fake clock and scheduler. */
internal class SimHarness(settings: SyncSettings? = null) {
    private val scheduled = mutableListOf<Pair<Double, () -> Unit>>()

    val player = SimPlayer()
    val theatreMs: Double get() = player.nowSeconds * 1000 + 1_000_000 // arbitrary epoch
    val log = mutableListOf<Pair<Double, SyncStatus>>()

    val engine = SyncEngine(player, { theatreMs }, { player.nowSeconds * 1000 }, settings,
        { delayMs, action -> scheduled.add(Pair(theatreMs + delayMs, action)) })

    /** Simulates [seconds] with fine physics steps and an engine tick every 250 ms. */
    fun run(seconds: Double, tick: Double = 0.25, step: Double = 0.005) {
        var untilTick = 0.0
        var t = 0.0
        while (t < seconds) {
            player.advance(step)
            for (i in scheduled.indices.reversed()) {
                if (scheduled[i].first <= theatreMs) {
                    val a = scheduled[i].second
                    scheduled.removeAt(i)
                    a()
                }
            }
            untilTick -= step
            if (untilTick <= 0) {
                engine.tick(tick)
                log.add(Pair(player.nowSeconds, engine.status))
                untilTick += tick
            }
            t += step
        }
    }

    /** True drift (not the engine's filtered estimate) against an anchor. */
    val trueDrift: Double get() = player.pos - engine.anchor!!.expectedAt(theatreMs)
}
