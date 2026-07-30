package fi.aalto.cs.hanami.encoding

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

internal object LengthPrefixedFields {
    fun encode(
        domain: String,
        vararg fields: ByteArray,
    ): ByteArray = encode(domain, fields.asIterable())

    fun encode(
        domain: String,
        fields: Iterable<ByteArray>,
    ): ByteArray {
        require(domain.isNotBlank()) { "framing domain must not be blank" }
        val materialized = fields.toList()
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { encoded ->
            encoded.writeInt(FORMAT_MAGIC)
            encoded.writeField(utf8(domain))
            encoded.writeInt(materialized.size)
            materialized.forEach { field -> encoded.writeField(field) }
        }
        return output.toByteArray()
    }

    fun encodeUtf8(
        domain: String,
        vararg fields: String,
    ): ByteArray = encode(domain, fields.map(::utf8))

    fun utf8(value: String): ByteArray = value.toByteArray(StandardCharsets.UTF_8)

    fun int(value: Int): ByteArray =
        ByteBuffer
            .allocate(Int.SIZE_BYTES)
            .putInt(value)
            .array()

    fun long(value: Long): ByteArray =
        ByteBuffer
            .allocate(Long.SIZE_BYTES)
            .putLong(value)
            .array()

    fun double(value: Double): ByteArray = long(value.toBits())

    fun nullableUtf8(value: String?): ByteArray = nullable(value?.let(::utf8))

    fun nullableLong(value: Long?): ByteArray = nullable(value?.let(::long))

    fun nullableDouble(value: Double?): ByteArray = nullable(value?.let(::double))

    fun nullable(value: ByteArray?): ByteArray {
        if (value == null) return byteArrayOf(ABSENT)
        return ByteArray(value.size + 1).also { encoded ->
            encoded[0] = PRESENT
            value.copyInto(encoded, destinationOffset = 1)
        }
    }

    private fun DataOutputStream.writeField(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private const val FORMAT_MAGIC = 0x484E4D31
    private const val ABSENT: Byte = 0
    private const val PRESENT: Byte = 1
}
