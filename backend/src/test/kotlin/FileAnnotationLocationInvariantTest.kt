package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.validation.FileAnnotationLocationInvariant
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class FileAnnotationLocationInvariantTest {
    @Test
    fun `backend matches the shared file key contract`() {
        val cases =
            Json
                .parseToJsonElement(Path("../test-fixtures/contracts/file-key-cases.json").readText())
                .jsonArray
        for (case in cases) {
            val contract = case.jsonObject
            val ref = contract.getValue("ref").jsonObject
            val weekId =
                ref
                    .getValue("weekId")
                    .jsonPrimitive.content
                    .toLong()
            val module = ref.getValue("module").jsonPrimitive.content
            val filename = ref.getValue("filename").jsonPrimitive.content
            val exerciseId =
                ref
                    .getValue("exerciseId")
                    .jsonPrimitive.content
                    .toLong()
            val submissionId =
                ref
                    .getValue("submissionId")
                    .jsonPrimitive.content
                    .toLong()
            val key =
                FileAnnotationLocationInvariant.canonicalFileKey(
                    weekId = weekId,
                    module = module,
                    filename = filename,
                    exerciseId = exerciseId,
                    submissionId = submissionId,
                )
            val expectedKey = contract.getValue("key").jsonPrimitive.content

            assertEquals(expectedKey, key, contract.getValue("name").jsonPrimitive.content)
            assertEquals(
                FileAnnotationLocationInvariant.ParsedFileKey(
                    weekId = weekId,
                    module = module,
                    filename = filename,
                    exerciseId = exerciseId,
                    submissionId = submissionId,
                ),
                FileAnnotationLocationInvariant.parseFileKey(key),
            )
        }
    }

    @Test
    fun `component boundaries cannot collide`() {
        val modulePath =
            FileAnnotationLocationInvariant.canonicalFileKey(
                weekId = 12,
                module = "course/modules",
                filename = "src/main.kt",
                exerciseId = 101,
                submissionId = 5001,
            )
        val filenamePath =
            FileAnnotationLocationInvariant.canonicalFileKey(
                weekId = 12,
                module = "course",
                filename = "modules/src/main.kt",
                exerciseId = 101,
                submissionId = 5001,
            )

        assertNotEquals(modulePath, filenamePath)
    }

    @Test
    fun `file references reject invalid path segments`() {
        listOf(
            "course//module" to "src/main.kt",
            "course/module" to "../main.kt",
            "course/module" to "src\\main.kt",
        ).forEach { (module, filename) ->
            assertFailsWith<InputValidationException> {
                FileAnnotationLocationInvariant.canonicalFileKey(
                    weekId = 1,
                    module = module,
                    filename = filename,
                    exerciseId = 2,
                    submissionId = 3,
                )
            }
        }
    }

    @Test
    fun `non-canonical and ambiguous keys are rejected`() {
        listOf(
            "1/course/modules/src/main.kt@2:3",
            "1/mod/a@b@2:3",
            "1/course%2fmodules/main.kt@2:3",
            "1/%6Dod/main.kt@2:3",
            "1/course%2F..%2Fmodule/main.kt@2:3",
            "1/mod/src%2F%2Fmain.kt@2:3",
        ).forEach { key ->
            assertFailsWith<InputValidationException>(key) {
                FileAnnotationLocationInvariant.validateFileKey(key)
            }
        }
    }
}
