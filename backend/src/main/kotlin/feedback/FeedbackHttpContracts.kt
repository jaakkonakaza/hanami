package fi.aalto.cs.hanami.feedback

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class StaffDocumentResponse(
    val id: String,
    val studentId: Long,
    val authorUserId: Long,
    val sharedWithStudent: Boolean,
    val updatedAtMillis: Long,
    val document: StoredDocumentContract,
)

@Serializable
data class StudentDocumentResponse(
    val id: String,
    val updatedAtMillis: Long,
    val document: StudentStoredDocumentContract,
)

@Serializable
data class SendEmailBody(
    val subject: String,
    val html: String,
    val documentId: String,
    val expectedUpdatedAtMillis: Long,
)

@Serializable
data class CreatedDocument(
    val id: String,
    val updatedAtMillis: Long,
)

@Serializable
data class EmailResult(
    val sent: Boolean,
    val recipients: List<String>,
    val updatedAtMillis: Long,
)

fun DocumentRecord.toStaffDocumentResponse(): StaffDocumentResponse {
    val shared = DocumentSummaryExtractor.isShared(content)
    return StaffDocumentResponse(
        id = id,
        studentId = studentId,
        authorUserId = authorUserId,
        sharedWithStudent = shared,
        updatedAtMillis = updatedAtMillis,
        document = Json.decodeFromString(content),
    )
}

fun DocumentRecord.toStudentDocumentResponse(): StudentDocumentResponse =
    StudentDocumentResponse(
        id = id,
        updatedAtMillis = updatedAtMillis,
        document = DocumentVisibility.projectForStudent(content),
    )
