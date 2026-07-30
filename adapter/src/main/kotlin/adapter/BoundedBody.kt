package fi.aalto.cs.hanami.adapter

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable

/** Reads at most [limit] bytes of a response and cancels the rest, so an upstream cannot flood the adapter. */
suspend fun HttpResponse.readBoundedBody(limit: Int): String = bodyAsChannel().readBoundedText(limit)

private suspend fun ByteReadChannel.readBoundedText(limit: Int): String {
    require(limit > 0) { "response body limit must be positive" }
    val buffer = ByteArray(limit + 1)
    var total = 0
    try {
        while (total < buffer.size) {
            when (val read = readAvailable(buffer, total, buffer.size - total)) {
                -1 -> break
                0 -> if (!awaitContent()) break
                else -> total += read
            }
        }
        return buffer.decodeToString(0, minOf(total, limit))
    } finally {
        cancel()
    }
}
