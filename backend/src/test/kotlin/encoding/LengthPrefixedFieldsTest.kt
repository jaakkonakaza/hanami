package fi.aalto.cs.hanami.encoding

import kotlin.test.Test
import kotlin.test.assertFalse

class LengthPrefixedFieldsTest {
    @Test
    fun `field boundaries and domains are unambiguous`() {
        val first = LengthPrefixedFields.encodeUtf8("example/v1", "a", "b\u0000c")
        val second = LengthPrefixedFields.encodeUtf8("example/v1", "a\u0000b", "c")
        val otherDomain = LengthPrefixedFields.encodeUtf8("other/v1", "a", "b\u0000c")

        assertFalse(first.contentEquals(second))
        assertFalse(first.contentEquals(otherDomain))
    }

    @Test
    fun `nullable fields distinguish absence from text and empty values`() {
        val absent =
            LengthPrefixedFields.encode(
                "nullable/v1",
                LengthPrefixedFields.nullableUtf8(null),
            )
        val literalNull =
            LengthPrefixedFields.encode(
                "nullable/v1",
                LengthPrefixedFields.nullableUtf8("null"),
            )
        val empty =
            LengthPrefixedFields.encode(
                "nullable/v1",
                LengthPrefixedFields.nullableUtf8(""),
            )

        assertFalse(absent.contentEquals(literalNull))
        assertFalse(absent.contentEquals(empty))
        assertFalse(literalNull.contentEquals(empty))
    }
}
