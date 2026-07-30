package fi.aalto.cs.hanami.grading

fun languageTags(
    tagSlugs: List<String>,
    courseLanguages: Collection<String>,
): List<String> = tagSlugs.filter { it in courseLanguages }

fun autoAssign(
    students: List<AssignableStudent>,
    assistants: List<AssignableAssistant>,
    existing: Map<Long, Long>,
    courseLanguages: List<String>,
    replaceExisting: Boolean = false,
): Map<Long, Long> {
    if (assistants.isEmpty()) return if (replaceExisting) emptyMap() else existing

    val assistantIds = assistants.mapTo(mutableSetOf()) { it.userId }
    val existingAssignments = if (replaceExisting) emptyMap() else existing.filterValues { it in assistantIds }
    val assignmentCounts = mutableMapOf<Long, Int>()
    for (assignee in existingAssignments.values) assignmentCounts.merge(assignee, 1, Int::plus)

    val result = existingAssignments.toMutableMap()
    val unassignedByEligibility =
        students
            .filterNot { it.studentId in result }
            .sortedWith(compareBy({ eligibleAssistants(it, assistants, courseLanguages).size }, { it.studentId }))
    for (student in unassignedByEligibility) {
        val leastLoadedAssistant =
            eligibleAssistants(student, assistants, courseLanguages).minWithOrNull(
                compareBy({ assignmentCounts[it.userId] ?: 0 }, { it.userId }),
            ) ?: continue
        result[student.studentId] = leastLoadedAssistant.userId
        assignmentCounts.merge(leastLoadedAssistant.userId, 1, Int::plus)
    }
    return result
}

internal fun eligibleAssistants(
    student: AssignableStudent,
    assistants: List<AssignableAssistant>,
    courseLanguages: List<String>,
): List<AssignableAssistant> {
    val language = student.tags.firstOrNull { it in courseLanguages }
    val compatible = if (language == null) assistants else assistants.filter { language in it.languages }
    val tagPool = compatible.filter { assistant -> assistant.gradingTags.any { it in student.tags } }
    return tagPool.ifEmpty { compatible }
}
