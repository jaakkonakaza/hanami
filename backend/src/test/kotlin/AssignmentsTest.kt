package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AssignmentsTest {
    private val fi = AssignableAssistant(userId = 20, languages = listOf("fi"))
    private val sv = AssignableAssistant(userId = 21, languages = listOf("sv"))
    private val fiEn = AssignableAssistant(userId = 22, languages = listOf("fi", "en"))

    private fun student(
        id: Long,
        vararg tags: String,
    ) = AssignableStudent(id, tags.toList())

    @Test
    fun `students go to TAs sharing their language`() {
        val result =
            autoAssign(
                students = listOf(student(1, "fi"), student(2, "sv"), student(3, "en")),
                assistants = listOf(fi, sv, fiEn),
                existing = emptyMap(),
                courseLanguages = listOf("en", "fi", "sv"),
            )
        assertTrue(result[1] in setOf(20L, 22L), "fi student to a fi TA, got ${result[1]}")
        assertEquals(21, result[2], "sv student to the sv TA")
        assertEquals(22, result[3], "en student to the only en TA")
    }

    @Test
    fun `unknown or missing languages fall back to the whole pool`() {
        val result =
            autoAssign(
                students = listOf(student(1), student(2, "club-42"), student(3, "de")),
                assistants = listOf(fi, sv),
                existing = emptyMap(),
                courseLanguages = listOf("en"),
            )
        assertEquals(3, result.size)
        assertTrue(result.values.all { it in setOf(20L, 21L) })
    }

    @Test
    fun `load balances deterministically with id tiebreak`() {
        val result =
            autoAssign(
                students = (1L..4L).map { student(it, "fi") },
                assistants = listOf(fi, fiEn),
                existing = emptyMap(),
                courseLanguages = listOf("fi"),
            )
        assertEquals(mapOf(1L to 20L, 2L to 22L, 3L to 20L, 4L to 22L), result)
    }

    @Test
    fun `existing assignments are kept and seed the load counters`() {
        val result =
            autoAssign(
                students = listOf(student(1, "fi"), student(2, "fi"), student(3, "fi")),
                assistants = listOf(fi, fiEn),
                existing = mapOf(1L to 20L, 2L to 20L),
                courseLanguages = listOf("fi"),
            )
        assertEquals(20, result[1])
        assertEquals(20, result[2])
        assertEquals(22, result[3], "the unloaded TA gets the new student")
    }

    @Test
    fun `manual assignment to a language-incompatible grader is preserved`() {
        val result =
            autoAssign(
                students = listOf(student(1, "fi"), student(2, "fi")),
                assistants = listOf(fi, sv),
                existing = mapOf(1L to 21L),
                courseLanguages = listOf("fi", "sv"),
            )
        assertEquals(21, result[1], "the manual override to the sv TA survives")
        assertEquals(20, result[2], "new students still follow language eligibility")

        val replaced =
            autoAssign(
                students = listOf(student(1, "fi"), student(2, "fi")),
                assistants = listOf(fi, sv),
                existing = mapOf(1L to 21L),
                courseLanguages = listOf("fi", "sv"),
                replaceExisting = true,
            )
        assertEquals(20, replaced[1], "replaceExisting reassigns to a compatible TA")
        assertEquals(20, replaced[2])
    }

    @Test
    fun `existing assignment to a departed TA is replaced`() {
        val result =
            autoAssign(
                students = listOf(student(1, "fi")),
                assistants = listOf(fi),
                existing = mapOf(1L to 99L),
                courseLanguages = listOf("fi"),
            )
        assertEquals(20, result[1])
    }

    @Test
    fun `replaceExisting reassigns everyone from scratch`() {
        val result =
            autoAssign(
                students = listOf(student(1, "sv"), student(2, "fi")),
                assistants = listOf(fi, sv),
                existing = mapOf(1L to 20L, 2L to 21L),
                courseLanguages = listOf("fi", "sv"),
                replaceExisting = true,
            )
        assertEquals(21, result[1], "sv student moves to the sv TA")
        assertEquals(20, result[2], "fi student moves to the fi TA")
    }

    @Test
    fun `tag claims narrow the compatible language pool`() {
        val andy = AssignableAssistant(userId = 30, languages = listOf("en"), gradingTags = listOf("andy"))
        val result =
            autoAssign(
                students = listOf(student(1, "fi", "andy"), student(2, "en"), student(3, "fi")),
                assistants = listOf(fi, andy),
                existing = emptyMap(),
                courseLanguages = listOf("en", "fi"),
            )
        assertEquals(20, result[1], "an incompatible tag claimant cannot receive the fi student")
        assertEquals(30, result[2], "no tag claim: en student language-matches the en TA")
        assertEquals(20, result[3], "no tag claim: fi student language-matches the fi TA")
    }

    @Test
    fun `configured language without a compatible grader stays unassigned`() {
        val result =
            autoAssign(
                students = listOf(student(1, "sv"), student(2, "fi")),
                assistants = listOf(fi),
                existing = emptyMap(),
                courseLanguages = listOf("fi", "sv"),
            )
        assertEquals(mapOf(2L to 20L), result)
    }

    @Test
    fun `tag pool load balances among multiple claimants`() {
        val a = AssignableAssistant(userId = 30, languages = emptyList(), gradingTags = listOf("club"))
        val b = AssignableAssistant(userId = 31, languages = emptyList(), gradingTags = listOf("club"))
        val result =
            autoAssign(
                students = (1L..4L).map { student(it, "club") },
                assistants = listOf(a, b, fi),
                existing = emptyMap(),
                courseLanguages = emptyList(),
            )
        assertEquals(mapOf(1L to 30L, 2L to 31L, 3L to 30L, 4L to 31L), result)
    }

    @Test
    fun `no assistants means no new assignments`() {
        val existing = mapOf(1L to 20L)
        assertEquals(existing, autoAssign(listOf(student(2)), emptyList(), existing, emptyList()))
        assertEquals(
            emptyMap(),
            autoAssign(listOf(student(2)), emptyList(), existing, emptyList(), replaceExisting = true),
        )
    }

    @Test
    fun `language tags match configured course languages exactly`() {
        assertEquals(
            listOf("en", "fi", "sv"),
            languageTags(listOf("en", "bo", "fi", "leo", "sv", "ana"), listOf("en", "fi", "sv")),
        )
    }
}
