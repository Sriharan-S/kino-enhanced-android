package me.sriharan.kino.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.math.BigDecimal
import java.math.RoundingMode

// xUnit's assertions as the C# tests use them, so the bounds port unchanged.

/** xUnit Assert.InRange: [low] ≤ [actual] ≤ [high]. */
internal fun assertInRange(actual: Double, low: Double, high: Double) =
    assertTrue("$actual is not in [$low, $high]", actual in low..high)

/** xUnit Assert.Equal(double, double, precision): equal once both are rounded to [precision] decimal places. */
internal fun assertEqualRounded(expected: Double, actual: Double, precision: Int) =
    assertEquals("expected $expected, got $actual (to $precision places)", round(expected, precision), round(actual, precision))

private fun round(v: Double, places: Int): BigDecimal = BigDecimal(v).setScale(places, RoundingMode.HALF_EVEN)
