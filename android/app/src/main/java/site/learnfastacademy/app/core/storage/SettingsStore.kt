package site.learnfastacademy.app.core.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore("lfa_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val wifiOnlyDownloads: Boolean = true,
    val dynamicColor: Boolean = false,
    val selectedBatchId: Long? = null,
    /** Last version whose "What's new" was shown (0 = fresh install). */
    val seenWhatsNew: Int = -1,
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val kTheme = stringPreferencesKey("theme")
    private val kWifi = booleanPreferencesKey("wifi_only")
    private val kDynamic = booleanPreferencesKey("dynamic_color")
    private val kBatch = longPreferencesKey("batch")
    private val kSeen = androidx.datastore.preferences.core.intPreferencesKey("seen_whats_new")

    val settings: Flow<AppSettings> = context.settingsStore.data.map {
        AppSettings(
            themeMode = it[kTheme]?.let { v -> runCatching { ThemeMode.valueOf(v) }.getOrNull() } ?: ThemeMode.SYSTEM,
            wifiOnlyDownloads = it[kWifi] ?: true,
            dynamicColor = it[kDynamic] ?: false,
            selectedBatchId = it[kBatch],
            seenWhatsNew = it[kSeen] ?: -1,
        )
    }

    suspend fun current() = settings.first()
    suspend fun setTheme(mode: ThemeMode) { context.settingsStore.edit { it[kTheme] = mode.name } }
    suspend fun setWifiOnly(v: Boolean) { context.settingsStore.edit { it[kWifi] = v } }
    suspend fun setDynamicColor(v: Boolean) { context.settingsStore.edit { it[kDynamic] = v } }
    suspend fun setSeenWhatsNew(code: Int) { context.settingsStore.edit { it[kSeen] = code } }
    suspend fun setSelectedBatch(id: Long?) {
        context.settingsStore.edit { if (id == null) it.remove(kBatch) else it[kBatch] = id }
    }
}
