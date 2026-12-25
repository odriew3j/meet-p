package io.github.odriew3j.meetp.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.odriew3j.meetp.BuildConfig
import io.github.odriew3j.meetp.domain.repository.PreferencesRepository
import io.github.odriew3j.meetp.domain.repository.SavedJoinPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.meetPDataStore: DataStore<Preferences> by preferencesDataStore(name = "meetp_prefs")

/**
 * Persists only the last used server URL and display name locally via Jetpack DataStore.
 * No chat history, room codes, or media are stored on disk.
 */
@Singleton
class DataStorePreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : PreferencesRepository {

    override val savedPrefs: Flow<SavedJoinPrefs> = context.meetPDataStore.data.map { prefs ->
        SavedJoinPrefs(
            serverUrl = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_SERVER_URL,
            displayName = prefs[KEY_DISPLAY_NAME].orEmpty(),
        )
    }

    override suspend fun saveJoinPrefs(serverUrl: String, displayName: String) {
        context.meetPDataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = serverUrl
            prefs[KEY_DISPLAY_NAME] = displayName
        }
    }

    private companion object {
        val KEY_SERVER_URL = stringPreferencesKey("server_url")
        val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")
    }
}
