package me.sriharan.kino.core.identity

import java.io.File
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The device secret (32 random bytes, generated once, never sent). Per-screen tokens are derived from it
 * so different screens can't link the same viewer (wiki docs §5).
 */
class DeviceIdentity private constructor(private val secret: ByteArray) {

    /** hex(HMAC-SHA256(deviceSecret, screenId)) */
    fun tokenFor(screenId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(screenId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        const val FILE_NAME = "device.key"

        /**
         * Loads or creates the secret kept in [dir] (the profile's data folder: on Android the app's files dir, or a
         * folder under it per profile; profiles let several instances run on one device for testing).
         */
        fun loadOrCreate(dir: File): DeviceIdentity {
            val file = File(dir, FILE_NAME)

            if (file.exists()) {
                val existing = file.readBytes()
                if (existing.size == 32) return DeviceIdentity(existing)
            }

            dir.mkdirs()
            val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            file.writeBytes(secret)
            return DeviceIdentity(secret)
        }

        fun fromSecret(secret: ByteArray): DeviceIdentity {
            require(secret.size == 32) { "secret must be 32 bytes" }
            return DeviceIdentity(secret.copyOf())
        }
    }
}
