package fi.aalto.cs.hanami.feedback

data class DocumentRecord(
    val id: String,
    val studentId: Long,
    val authorUserId: Long,
    val content: String,
    val updatedAtMillis: Long,
)
