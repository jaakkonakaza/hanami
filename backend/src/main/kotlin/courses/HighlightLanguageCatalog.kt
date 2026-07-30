package fi.aalto.cs.hanami.courses

object HighlightLanguageCatalog {
    private val extensionsById: Map<String, List<String>> =
        checkNotNull(
            HighlightLanguageCatalog::class.java.getResourceAsStream("/shiki-languages.txt"),
        ).bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).associate { line ->
                val fields = line.split('\t')
                fields.first() to fields.drop(1)
            }
        }

    val ids: Set<String> = extensionsById.keys

    fun extensionsFor(languageIds: List<String>): List<String> =
        languageIds
            .flatMap { extensionsById.getValue(it) }
            .distinct()
}
