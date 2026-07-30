package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.ids.HanamiIds

internal fun allocateCodeQuestionIds(
    count: Int,
    newId: () -> String,
    excluded: Set<String> = emptySet(),
): List<String> {
    val allocated = linkedSetOf<String>()
    repeat(count * HanamiIds.CREATE_ATTEMPTS) {
        val id = newId()
        check(HanamiIds.isValid(id)) { "generated an invalid Hanami id" }
        if (id !in excluded) allocated += id
        if (allocated.size == count) return allocated.toList()
    }
    error("could not allocate $count distinct Hanami ids")
}
