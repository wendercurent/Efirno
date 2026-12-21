package tv.volna.live

import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature

internal fun catalogHash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }

internal data class CloudIndex(val version: Long, val size: Int, val digest: String) {
    fun matches(bytes: ByteArray) = bytes.size == size && catalogHash(bytes) == digest
}

internal fun signedIndex(message: String, signature: ByteArray, key: PublicKey, floor: Long): CloudIndex {
    require(message.length in 1..160 && Signature.getInstance("SHA256withRSA").run {
        initVerify(key)
        update(message.toByteArray())
        verify(signature)
    })
    val fields = message.split(' ')
    require(fields.size == 4 && fields[0] == "Efirno.3")
    return CloudIndex(fields[1].toLong(),fields[2].toInt(),fields[3]).also {
        require(it.version > 0 && it.version >= floor && it.size in 1..8388608 &&
            it.digest.matches(Regex("[a-f0-9]{64}")))
    }
}
