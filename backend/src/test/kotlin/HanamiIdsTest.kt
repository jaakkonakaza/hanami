package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.ids.HanamiIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HanamiIdsTest {
    @Test
    fun `generated ids follow the shared contract`() {
        val ids = List(1_000) { HanamiIds.generate() }

        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all(HanamiIds::isValid))
        assertFalse(HanamiIds.isValid("short"))
        assertFalse(HanamiIds.isValid("invalid_id!"))
    }
}
