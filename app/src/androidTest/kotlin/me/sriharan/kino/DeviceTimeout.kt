package me.sriharan.kino

import android.os.Looper
import android.util.Log
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A device test that hangs fails after [minutes] instead of holding the CI job for hours, and says where the app's
 * main thread and the test were stuck (the job's own log needs admin rights to read; failures show as annotations).
 * Outermost rule (order 0), so the activity's start and close are timed too.
 */
class DeviceTimeout(private val minutes: Long = 4) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            var failure: Throwable? = null
            val test = Thread({
                try { base.evaluate() } catch (t: Throwable) { failure = t }
            }, "kino-device-test")
            test.start()
            test.join(minutes * 60_000)
            if (test.isAlive) {
                fun stack(t: Thread) = t.stackTrace.take(30).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                val why = "${description.methodName} still running after $minutes min. Main thread: ${stack(Looper.getMainLooper().thread)} || Test: ${stack(test)}"
                Log.e("KinoDeviceTest", why)
                test.interrupt()
                throw AssertionError(why)
            }
            failure?.let { throw it }
        }
    }
}
