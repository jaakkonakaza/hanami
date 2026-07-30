package fi.aalto.cs.hanami.preferences

import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.upsert
import java.sql.Connection

@Serializable
data class UserPreferences(
    val locale: String? = null,
    val themeMode: String? = null,
    val codeThemeMode: String? = null,
    val lightCodeTheme: String? = null,
    val darkCodeTheme: String? = null,
    val filters: JsonObject = JsonObject(emptyMap()),
    val updatedAtMillis: Long? = null,
)

@Serializable
data class UserPreferencesPatch(
    val locale: String? = null,
    val themeMode: String? = null,
    val codeThemeMode: String? = null,
    val lightCodeTheme: String? = null,
    val darkCodeTheme: String? = null,
    val filters: JsonObject? = null,
)

internal object UserPreferencesTable : Table("user_preferences") {
    val userId = long("user_id")
    val locale = varchar("locale", 10).nullable()
    val themeMode = varchar("theme_mode", 10).nullable()
    val codeThemeMode = varchar("code_theme_mode", 10).nullable()
    val lightCodeTheme = varchar("light_code_theme", 40).nullable()
    val darkCodeTheme = varchar("dark_code_theme", 40).nullable()
    val filters = text("filters")
    val updatedAtMillis = long("updated_at_millis")

    override val primaryKey = PrimaryKey(userId)
}

internal class UserPreferencesStore(
    private val db: Database,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun get(userId: Long): UserPreferences = transaction(db) { getRow(userId) }

    private fun getRow(userId: Long): UserPreferences =
        UserPreferencesTable
            .selectAll()
            .where { UserPreferencesTable.userId eq userId }
            .firstOrNull()
            ?.let { row ->
                UserPreferences(
                    locale = row[UserPreferencesTable.locale],
                    themeMode = row[UserPreferencesTable.themeMode],
                    codeThemeMode = row[UserPreferencesTable.codeThemeMode],
                    lightCodeTheme = row[UserPreferencesTable.lightCodeTheme],
                    darkCodeTheme = row[UserPreferencesTable.darkCodeTheme],
                    filters = json.parseToJsonElement(row[UserPreferencesTable.filters]).jsonObject,
                    updatedAtMillis = row[UserPreferencesTable.updatedAtMillis],
                )
            }
            ?: UserPreferences()

    fun patch(
        userId: Long,
        patch: UserPreferencesPatch,
    ): UserPreferences =
        transaction(db = db, transactionIsolation = Connection.TRANSACTION_SERIALIZABLE) {
            maxAttempts = 3
            validate(patch)
            val current = getRow(userId)
            val mergedFilters = current.filters.toMutableMap()
            patch.filters?.forEach { (scope, value) ->
                when (value) {
                    JsonNull -> mergedFilters.remove(scope)
                    is JsonObject -> mergedFilters[scope] = value
                    else -> throw InputValidationException("preference filter scopes must contain objects or null")
                }
            }
            val updatedAtMillis = nowMillis()
            val updated =
                current.copy(
                    locale = patch.locale ?: current.locale,
                    themeMode = patch.themeMode ?: current.themeMode,
                    codeThemeMode = patch.codeThemeMode ?: current.codeThemeMode,
                    lightCodeTheme = patch.lightCodeTheme ?: current.lightCodeTheme,
                    darkCodeTheme = patch.darkCodeTheme ?: current.darkCodeTheme,
                    filters = JsonObject(mergedFilters),
                    updatedAtMillis = updatedAtMillis,
                )
            val encodedFilters = json.encodeToString(JsonObject.serializer(), updated.filters)
            validateInput(encodedFilters.length <= MAX_FILTERS_CHARS) { "preference filters are too large" }
            UserPreferencesTable.upsert {
                it[UserPreferencesTable.userId] = userId
                it[UserPreferencesTable.locale] = updated.locale
                it[UserPreferencesTable.themeMode] = updated.themeMode
                it[UserPreferencesTable.codeThemeMode] = updated.codeThemeMode
                it[UserPreferencesTable.lightCodeTheme] = updated.lightCodeTheme
                it[UserPreferencesTable.darkCodeTheme] = updated.darkCodeTheme
                it[UserPreferencesTable.filters] = encodedFilters
                it[UserPreferencesTable.updatedAtMillis] = updatedAtMillis
            }
            updated
        }

    private fun validate(patch: UserPreferencesPatch) {
        patch.locale?.let { validateInput(it in LOCALES) { "unsupported locale" } }
        patch.themeMode?.let { validateInput(it in THEME_MODES) { "unsupported theme mode" } }
        patch.codeThemeMode?.let { validateInput(it in THEME_MODES) { "unsupported code theme mode" } }
        patch.lightCodeTheme?.let { validateInput(it in LIGHT_CODE_THEMES) { "unsupported light code theme" } }
        patch.darkCodeTheme?.let { validateInput(it in DARK_CODE_THEMES) { "unsupported dark code theme" } }
        patch.filters?.keys?.forEach { scope ->
            validateInput(FILTER_SCOPE.matches(scope)) { "invalid preference filter scope" }
        }
    }

    companion object {
        private const val MAX_FILTERS_CHARS = 32_000
        private val FILTER_SCOPE = Regex("[a-z0-9:_-]{1,120}")
        private val LOCALES = setOf("en", "fi")
        private val THEME_MODES = setOf("light", "dark", "system")
        private val LIGHT_CODE_THEMES = setOf("vitesse-light", "github-light", "catppuccin-latte")
        private val DARK_CODE_THEMES = setOf("vitesse-black", "github-dark", "catppuccin-mocha")
        private val json = Json
    }
}
