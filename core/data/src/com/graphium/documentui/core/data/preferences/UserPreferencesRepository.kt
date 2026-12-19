package com.graphium.documentui.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.graphium.documentui.core.model.DashboardSection
import com.graphium.documentui.core.model.GroupMode
import com.graphium.documentui.core.model.SortDirection
import com.graphium.documentui.core.model.SortField
import com.graphium.documentui.core.model.ThemeMode
import com.graphium.documentui.core.model.UserPreferences
import com.graphium.documentui.core.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.graphiumPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "graphium_user_prefs"
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_DIRECTION = stringPreferencesKey("sort_direction")
        val GROUP_MODE = stringPreferencesKey("group_mode")
        val CONTENT_INDEXING = booleanPreferencesKey("content_indexing")
        val DASHBOARD_SECTIONS = stringSetPreferencesKey("dashboard_sections")
        val VAULT_BIOMETRIC = booleanPreferencesKey("vault_biometric")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val VAULT_PIN_SALT = stringPreferencesKey("vault_pin_salt")
        val SAF_TREES = stringSetPreferencesKey("saf_trees")
    }

    val preferencesFlow: Flow<UserPreferences> = context.graphiumPrefsDataStore.data.map { prefs ->
        val sections = prefs[Keys.DASHBOARD_SECTIONS]
            ?.mapNotNull { name -> runCatching { DashboardSection.valueOf(name) }.getOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: DashboardSection.entries.toSet()

        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            defaultViewMode = prefs[Keys.VIEW_MODE]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
                ?: ViewMode.LIST,
            sortField = prefs[Keys.SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
                ?: SortField.NAME,
            sortDirection = prefs[Keys.SORT_DIRECTION]?.let { runCatching { SortDirection.valueOf(it) }.getOrNull() }
                ?: SortDirection.ASCENDING,
            groupMode = prefs[Keys.GROUP_MODE]?.let { runCatching { GroupMode.valueOf(it) }.getOrNull() }
                ?: GroupMode.FOLDERS_FIRST,
            contentIndexingEnabled = prefs[Keys.CONTENT_INDEXING] ?: true,
            enabledDashboardSections = sections,
            vaultBiometricEnabled = prefs[Keys.VAULT_BIOMETRIC] ?: true
        )
    }

    val safTreeUrisFlow: Flow<Set<String>> = context.graphiumPrefsDataStore.data.map { prefs ->
        prefs[Keys.SAF_TREES] ?: emptySet()
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.graphiumPrefsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.graphiumPrefsDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        context.graphiumPrefsDataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    suspend fun setViewMode(mode: ViewMode) {
        context.graphiumPrefsDataStore.edit { it[Keys.VIEW_MODE] = mode.name }
    }

    suspend fun setSort(field: SortField, direction: SortDirection) {
        context.graphiumPrefsDataStore.edit {
            it[Keys.SORT_FIELD] = field.name
            it[Keys.SORT_DIRECTION] = direction.name
        }
    }

    suspend fun setGroupMode(mode: GroupMode) {
        context.graphiumPrefsDataStore.edit { it[Keys.GROUP_MODE] = mode.name }
    }

    suspend fun setContentIndexingEnabled(enabled: Boolean) {
        context.graphiumPrefsDataStore.edit { it[Keys.CONTENT_INDEXING] = enabled }
    }

    suspend fun toggleDashboardSection(section: DashboardSection) {
        context.graphiumPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.DASHBOARD_SECTIONS]
                ?.mapNotNull { runCatching { DashboardSection.valueOf(it) }.getOrNull() }
                ?.toMutableSet()
                ?: DashboardSection.entries.toMutableSet()
            if (current.contains(section) && current.size > 1) {
                current.remove(section)
            } else {
                current.add(section)
            }
            prefs[Keys.DASHBOARD_SECTIONS] = current.map { it.name }.toSet()
        }
    }

    suspend fun setVaultBiometric(enabled: Boolean) {
        context.graphiumPrefsDataStore.edit { it[Keys.VAULT_BIOMETRIC] = enabled }
    }

    suspend fun saveVaultPinHash(hashBase64: String, saltBase64: String) {
        context.graphiumPrefsDataStore.edit {
            it[Keys.VAULT_PIN_HASH] = hashBase64
            it[Keys.VAULT_PIN_SALT] = saltBase64
        }
    }

    suspend fun getVaultPinCredentials(): Pair<String, String>? {
        val prefs = context.graphiumPrefsDataStore.data.first()
        val hash = prefs[Keys.VAULT_PIN_HASH] ?: return null
        val salt = prefs[Keys.VAULT_PIN_SALT] ?: return null
        return hash to salt
    }

    suspend fun addSafTreeUri(uriString: String) {
        context.graphiumPrefsDataStore.edit { prefs ->
            val current = (prefs[Keys.SAF_TREES] ?: emptySet()).toMutableSet()
            current.add(uriString)
            prefs[Keys.SAF_TREES] = current
        }
    }

    suspend fun removeSafTreeUri(uriString: String) {
        context.graphiumPrefsDataStore.edit { prefs ->
            val current = (prefs[Keys.SAF_TREES] ?: emptySet()).toMutableSet()
            current.remove(uriString)
            prefs[Keys.SAF_TREES] = current
        }
    }
}
