package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.encoding.InternalResponseTooLargeException
import fi.aalto.cs.hanami.encoding.MAX_INTERNAL_JSON_RESPONSE_BYTES
import fi.aalto.cs.hanami.encoding.encodeInternalJsonResponse
import fi.aalto.cs.hanami.encoding.internalJson
import fi.aalto.cs.hanami.encoding.internalJsonResponseBytes
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InternalJsonResponseTest {
    @Test
    fun `internal JSON response accepts the exact byte ceiling and rejects one more`() {
        val fixedBytes = internalJsonResponseBytes(Payload.serializer(), Payload(""))
        val exact = Payload("x".repeat(MAX_INTERNAL_JSON_RESPONSE_BYTES - fixedBytes))

        assertEquals(
            internalJson.encodeToString(Payload.serializer(), exact),
            encodeInternalJsonResponse(Payload.serializer(), exact),
        )
        assertFailsWith<InternalResponseTooLargeException> {
            encodeInternalJsonResponse(Payload.serializer(), exact.copy(value = exact.value + "x"))
        }
    }

    @Test
    fun `internal JSON response rejects non-standard JSON values and syntax`() {
        assertFailsWith<SerializationException> {
            internalJson.encodeToString(FloatingPayload.serializer(), FloatingPayload(Double.NaN))
        }
        assertFailsWith<SerializationException> {
            internalJson.decodeFromString(Payload.serializer(), """{value:"unquoted key"}""")
        }
    }

    @Serializable
    private data class Payload(
        val value: String,
    )

    @Serializable
    private data class FloatingPayload(
        val value: Double,
    )
}
