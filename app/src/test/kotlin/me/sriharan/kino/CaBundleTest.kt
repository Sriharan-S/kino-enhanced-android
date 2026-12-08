package me.sriharan.kino

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * libmpv's CA bundle (assets/cacert.pem): curl's cacert.pem, pinned to the checksum curl publishes beside it
 * (https://curl.se/ca/cacert.pem.sha256). To update: download both, check they match, replace the file and this pin.
 */
class CaBundleTest {
    @Test
    fun the_ca_bundle_is_curls_pinned_cacert() {
        val file = File("src/main/assets/cacert.pem")
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("e356a5219f234da64b8589947e3a6f1ed9fc0906358c8d354d804bf3c0ff2f12", sha)
        assertTrue(file.readText().contains("Certificate data from Mozilla"))
    }
}
