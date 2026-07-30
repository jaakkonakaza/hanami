package fi.aalto.cs.hanami.adapter

import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The adapter and the backend are separate Gradle builds, so their shared toolchain can drift apart. */
class VersionCatalogTest {
    @Test
    fun `shared toolchain versions match the backend catalog`() {
        val adapter = versions("gradle/libs.versions.toml")
        val backend = versions("../backend/gradle/libs.versions.toml")

        listOf("kotlin", "ktor", "detekt", "spotless", "logback").forEach { library ->
            assertEquals(backend[library], adapter[library], "$library version")
        }
    }

    private fun versions(path: String): Map<String, String> =
        Path(path)
            .readText()
            .substringAfter("[versions]")
            .substringBefore("[libraries]")
            .lines()
            .mapNotNull { line ->
                val name = line.substringBefore('=').trim()
                val value = line.substringAfter('=', "").trim().removeSurrounding("\"")
                if (name.isEmpty() || value.isEmpty()) null else name to value
            }.toMap()
}
