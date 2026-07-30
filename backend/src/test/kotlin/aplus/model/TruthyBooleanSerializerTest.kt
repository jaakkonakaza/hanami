package fi.aalto.cs.hanami.aplus.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class TruthyBooleanSerializerTest {
    @Serializable
    private data class Holder(
        @Serializable(with = TruthyBooleanSerializer::class)
        val value: Boolean,
    )

    private val json = Json

    private fun parse(raw: String): Boolean = json.decodeFromString<Holder>("""{"value": $raw}""").value

    @Test
    fun `parses plain booleans`() {
        assertEquals(true, parse("true"))
        assertEquals(false, parse("false"))
    }

    @Test
    fun `treats empty array as false, like A+ serializing a falsy Python value`() {
        assertEquals(false, parse("[]"))
    }

    @Test
    fun `treats non-empty array as true`() {
        assertEquals(true, parse("""[{"key": "file1"}]"""))
    }

    @Test
    fun `treats null as false`() {
        assertEquals(false, parse("null"))
    }

    @Test
    fun `round-trips through serialization as a plain boolean`() {
        assertEquals("""{"value":true}""", json.encodeToString(Holder(true)))
    }
}
