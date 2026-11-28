package net.afanasev.otonfm.theme.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import net.afanasev.otonfm.common.log.Logger

// Must stay a top-level singleton delegate: DataStore throws if more than one instance is
// created against the same underlying file, which would happen if this lived per-ThemeStore-instance.
// The file name is kept from when this lived in radio-player's :core, so users keep their saved theme.
private val Context.themeDataStore by preferencesDataStore(name = "radio_player_settings")

private val KEY_THEME = stringPreferencesKey("theme")

class ThemeStore(private val context: Context) {

    /**
     * Also keeps the `theme` analytics user property up to date, so reports cover users who never
     * changed the theme, not only those who sent `theme_select`.
     */
    val theme: Flow<ThemeMode> = context.themeDataStore.data
        .map { prefs ->
            prefs[KEY_THEME]?.let { name -> runCatching { ThemeMode.valueOf(name) }.getOrNull() }
                ?: ThemeMode.ARTWORK
        }
        .distinctUntilChanged()
        .onEach { Logger.setThemeProperty(it.name) }

    /** Logs `theme_select` only when the theme changes, not when the current one is picked again. */
    suspend fun saveTheme(theme: ThemeMode) {
        var changed = false
        context.themeDataStore.edit { prefs ->
            changed = (prefs[KEY_THEME] ?: ThemeMode.ARTWORK.name) != theme.name
            prefs[KEY_THEME] = theme.name
        }
        if (changed) Logger.onThemeSelect(theme.name)
    }
}
