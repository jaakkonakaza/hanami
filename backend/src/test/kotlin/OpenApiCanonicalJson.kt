package fi.aalto.cs.hanami

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The server builds specifications through maps whose iteration order is not stable, so two runs
 * emit the same document with keys in different places. The committed artifacts are compared byte
 * for byte, so this function sorts every object key; a run that changed nothing would otherwise
 * fail the check.
 */
internal fun canonicalOpenApiJson(document: JsonElement): String = canonicalPrinter.encodeToString(JsonElement.serializer(), sortKeys(document))

private val canonicalPrinter =
    Json {
        prettyPrint = true
        prettyPrintIndent = "    "
    }

private fun sortKeys(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to sortKeys(it.value) })
        is JsonArray -> JsonArray(element.map(::sortKeys))
        else -> element
    }
