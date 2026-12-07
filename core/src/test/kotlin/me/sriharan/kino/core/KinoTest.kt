package me.sriharan.kino.core

import org.junit.Assert.assertEquals
import org.junit.Test

class KinoTest {
    @Test
    fun device_is_android() = assertEquals("android", Kino.DEVICE)
}
