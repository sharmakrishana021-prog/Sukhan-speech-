package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.VoiceProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.themeDataStore by preferencesDataStore(name = "sukhan_preferences")

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

class ThemePreferences(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme_mode")
    private val voiceKey = stringPreferencesKey("voice_profile")

    val themeMode: Flow<ThemeMode> = context.themeDataStore.data.map { prefs ->
        val raw = prefs[themeKey]
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.DARK
    }

    val voiceProfile: Flow<VoiceProfile> = context.themeDataStore.data.map { prefs ->
        VoiceProfile.fromId(prefs[voiceKey])
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.themeDataStore.edit { prefs ->
            prefs[themeKey] = mode.name
        }
    }

    suspend fun setVoiceProfile(profile: VoiceProfile) {
        context.themeDataStore.edit { prefs ->
            prefs[voiceKey] = profile.id
        }
    }
}
