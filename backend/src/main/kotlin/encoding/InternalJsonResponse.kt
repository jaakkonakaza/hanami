package fi.aalto.cs.hanami.encoding

import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

internal const val MAX_INTERNAL_JSON_RESPONSE_BYTES = 1_750_000

internal class InternalResponseTooLargeException : IllegalStateException("Internal JSON response exceeds the server response contract")

internal val internalJson =
    Json {
        encodeDefaults = true
    }

internal fun <T> internalJsonResponseBytes(
    serializer: SerializationStrategy<T>,
    value: T,
): Int =
    internalJson
        .encodeToString(serializer, value)
        .encodeToByteArray()
        .size

internal fun <T> encodeInternalJsonResponse(
    serializer: SerializationStrategy<T>,
    value: T,
): String {
    val encoded = internalJson.encodeToString(serializer, value)
    if (encoded.encodeToByteArray().size > MAX_INTERNAL_JSON_RESPONSE_BYTES) {
        throw InternalResponseTooLargeException()
    }
    return encoded
}
