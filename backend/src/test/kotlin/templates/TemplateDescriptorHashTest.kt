package fi.aalto.cs.hanami.templates

import kotlin.test.Test
import kotlin.test.assertNotEquals

class TemplateDescriptorHashTest {
    @Test
    fun `descriptor hash distinguishes delimiters inside URL and version`() {
        val first = TemplateModuleDescriptor("first", "a", "b\u0000c")
        val second = TemplateModuleDescriptor("second", "a\u0000b", "c")

        assertNotEquals(first.descriptorHash, second.descriptorHash)
    }
}
