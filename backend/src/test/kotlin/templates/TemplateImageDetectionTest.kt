package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.templateSubmissionFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplateImageDetectionTest {
    @Test
    fun `listed image extensions are detected in any case`() {
        assertTrue(templateSubmissionFile("diagram.svg", "<svg />").isImage())
        assertTrue(templateSubmissionFile("photo.PNG", "binary").isImage())
    }

    @Test
    fun `media-typed images outside the extension list are detected`() {
        assertTrue(templateSubmissionFile("scan.tiff", "binary").isImage())
        assertTrue(templateSubmissionFile("bitmap.bmp", "binary").isImage())
    }

    @Test
    fun `source and extensionless files are not images`() {
        assertFalse(templateSubmissionFile("functions.py", "print()").isImage())
        assertFalse(templateSubmissionFile("README", "text").isImage())
    }
}
