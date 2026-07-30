package fi.aalto.cs.hanami.preferences

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Reads and updates preferences for one Hanami user. */
class PreferencesService internal constructor(
    private val store: UserPreferencesStore,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun get(userId: Long): UserPreferences = withContext(databaseDispatcher) { store.get(userId) }

    suspend fun patch(
        userId: Long,
        patch: UserPreferencesPatch,
    ): UserPreferences = withContext(databaseDispatcher) { store.patch(userId, patch) }
}
