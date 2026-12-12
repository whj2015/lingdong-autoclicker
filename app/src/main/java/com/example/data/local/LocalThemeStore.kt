package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.firebase.PresetImportResult
import com.example.data.firebase.PresetJsonCodec
import com.example.data.update.GitReleaseUpdater
import com.example.data.model.ClickMode
import com.example.data.model.ClickPoint
import com.example.data.model.ClickPreset
import com.example.data.model.PresetBounds
import com.example.data.model.StarterPresets
import com.example.data.model.StopMode
import com.example.data.model.ThemeMode
import com.example.data.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.clickerDataStore by preferencesDataStore(name = "lingdong_local_prefs")

class LocalThemeStore(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme_mode")
    private val hapticKey = booleanPreferencesKey("haptic_feedback")
    private val soundKey = booleanPreferencesKey("sound_feedback")
    private val onboardingKey = booleanPreferencesKey("onboarding_completed")
    private val opacityKey = doublePreferencesKey("floating_panel_opacity")
    private val hideTargetsKey = booleanPreferencesKey("hide_targets_in_stealth")
    private val localPresetsKey = stringPreferencesKey("local_presets_json")
    private val localSeededKey = booleanPreferencesKey("local_presets_seeded")
    private val updateRepoKey = stringPreferencesKey("git_update_repo")

    val updateRepoFlow: Flow<String> = context.clickerDataStore.data.map { prefs ->
        prefs[updateRepoKey]?.takeIf { it.isNotBlank() } ?: GitReleaseUpdater.DEFAULT_REPO_SLUG
    }

    val themeModeFlow: Flow<ThemeMode> = context.clickerDataStore.data.map { prefs ->
        ThemeMode.fromRaw(prefs[themeKey])
    }

    val localPreferencesFlow: Flow<UserPreferences> = context.clickerDataStore.data.map { prefs ->
        UserPreferences(
            id = "default",
            userId = "local",
            themeMode = ThemeMode.fromRaw(prefs[themeKey]).name,
            hapticFeedback = prefs[hapticKey] ?: true,
            soundFeedback = prefs[soundKey] ?: false,
            onboardingCompleted = prefs[onboardingKey] ?: false,
            floatingPanelOpacity = (prefs[opacityKey] ?: 0.92).coerceIn(0.35, 1.0),
            hideTargetsInStealth = prefs[hideTargetsKey] ?: true
        )
    }

    val localPresetsFlow: Flow<List<ClickPreset>> = context.clickerDataStore.data.map { prefs ->
        val raw = prefs[localPresetsKey]
        if (raw.isNullOrBlank()) {
            if (prefs[localSeededKey] == true) emptyList() else StarterPresets.starterBundle("local")
                .mapIndexed { idx, p -> p.copy(id = "local_starter_$idx") }
        } else {
            decodeLocalPresets(raw)
        }
    }

    suspend fun ensureLocalSeeded() {
        context.clickerDataStore.edit { prefs ->
            if (prefs[localSeededKey] != true) {
                val starters = StarterPresets.starterBundle("local")
                    .mapIndexed { idx, p -> p.copy(id = "local_starter_$idx") }
                prefs[localPresetsKey] = encodeLocalPresets(starters)
                prefs[localSeededKey] = true
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.clickerDataStore.edit { prefs ->
            prefs[themeKey] = mode.name
        }
    }

    suspend fun saveUpdateRepo(repo: String) {
        context.clickerDataStore.edit { prefs ->
            prefs[updateRepoKey] = repo.trim()
        }
    }

    suspend fun saveLocalPreferences(userPrefs: UserPreferences) {
        context.clickerDataStore.edit { prefs ->
            prefs[themeKey] = userPrefs.themeModeEnum.name
            prefs[hapticKey] = userPrefs.hapticFeedback
            prefs[soundKey] = userPrefs.soundFeedback
            prefs[onboardingKey] = userPrefs.onboardingCompleted
            prefs[opacityKey] = userPrefs.floatingPanelOpacity.coerceIn(0.35, 1.0)
            prefs[hideTargetsKey] = userPrefs.hideTargetsInStealth
        }
    }

    suspend fun createLocalPreset(preset: ClickPreset): String {
        val newId = "local_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val saved = preset.copy(id = newId, userId = "local")
        context.clickerDataStore.edit { prefs ->
            val current = readListFromPrefs(prefs[localPresetsKey], prefs[localSeededKey] == true)
            prefs[localPresetsKey] = encodeLocalPresets(listOf(saved) + current)
            prefs[localSeededKey] = true
        }
        return newId
    }

    suspend fun updateLocalPreset(preset: ClickPreset) {
        context.clickerDataStore.edit { prefs ->
            val current = readListFromPrefs(prefs[localPresetsKey], prefs[localSeededKey] == true)
            val updated = current.map { if (it.id == preset.id) preset.copy(userId = "local") else it }
            prefs[localPresetsKey] = encodeLocalPresets(updated)
            prefs[localSeededKey] = true
        }
    }

    suspend fun toggleLocalFavorite(presetId: String, favorite: Boolean) {
        context.clickerDataStore.edit { prefs ->
            val current = readListFromPrefs(prefs[localPresetsKey], prefs[localSeededKey] == true)
            val updated = current.map { if (it.id == presetId) it.copy(favorite = favorite) else it }
            prefs[localPresetsKey] = encodeLocalPresets(updated)
            prefs[localSeededKey] = true
        }
    }

    suspend fun deleteLocalPreset(presetId: String) {
        context.clickerDataStore.edit { prefs ->
            val current = readListFromPrefs(prefs[localPresetsKey], prefs[localSeededKey] == true)
            val updated = current.filterNot { it.id == presetId }
            prefs[localPresetsKey] = encodeLocalPresets(updated)
            prefs[localSeededKey] = true
        }
    }

    suspend fun restoreLocalDefaults(resetPresetsToo: Boolean) {
        context.clickerDataStore.edit { prefs ->
            prefs[themeKey] = ThemeMode.SYSTEM.name
            prefs[hapticKey] = true
            prefs[soundKey] = false
            prefs[onboardingKey] = true
            prefs[opacityKey] = 0.92
            prefs[hideTargetsKey] = true
            prefs[updateRepoKey] = GitReleaseUpdater.DEFAULT_REPO_SLUG
            if (resetPresetsToo) {
                val starters = StarterPresets.starterBundle("local")
                    .mapIndexed { idx, p -> p.copy(id = "local_starter_$idx") }
                prefs[localPresetsKey] = encodeLocalPresets(starters)
                prefs[localSeededKey] = true
            }
        }
    }

    private fun readListFromPrefs(raw: String?, seeded: Boolean): List<ClickPreset> {
        return if (raw.isNullOrBlank()) {
            if (seeded) emptyList()
            else StarterPresets.starterBundle("local").mapIndexed { idx, p -> p.copy(id = "local_starter_$idx") }
        } else {
            decodeLocalPresets(raw)
        }
    }

    private fun encodeLocalPresets(list: List<ClickPreset>): String {
        val arr = JSONArray()
        list.forEach { preset ->
            arr.put(JSONObject().apply {
                put("id", preset.id)
                put("name", preset.name)
                put("description", preset.description)
                put("mode", preset.clickModeEnum.name)
                put("intervalMs", preset.intervalMs)
                put("pressDurationMs", preset.pressDurationMs)
                put("randomOffsetPx", preset.randomOffsetPx)
                put("randomIntervalJitterMs", preset.randomIntervalJitterMs)
                put("stopMode", preset.stopModeEnum.name)
                put("stopDurationSec", preset.stopDurationSec)
                put("stopCount", preset.stopCount)
                put("antiDetectEnabled", preset.antiDetectEnabled)
                put("favorite", preset.favorite)
                put("points", JSONArray().apply {
                    preset.points.forEach { pt ->
                        put(JSONObject().apply {
                            put("xRatio", pt.xRatio)
                            put("yRatio", pt.yRatio)
                            put("delayMs", pt.delayMs)
                            put("label", pt.label)
                        })
                    }
                })
            })
        }
        return JSONObject().put("presets", arr).toString()
    }

    private fun decodeLocalPresets(raw: String): List<ClickPreset> {
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("presets") ?: return emptyList()
            val list = mutableListOf<ClickPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val ptsArr = obj.optJSONArray("points")
                val points = mutableListOf<ClickPoint>()
                if (ptsArr != null) {
                    for (j in 0 until ptsArr.length()) {
                        val pObj = ptsArr.optJSONObject(j) ?: continue
                        points.add(
                            ClickPoint(
                                xRatio = pObj.optDouble("xRatio", 0.5).coerceIn(0.05, 0.95),
                                yRatio = pObj.optDouble("yRatio", 0.5).coerceIn(0.05, 0.95),
                                delayMs = pObj.optLong("delayMs", 0L).coerceIn(0L, PresetBounds.MAX_INTERVAL_MS),
                                label = pObj.optString("label", "点位 ${j + 1}").ifBlank { "点位 ${j + 1}" }.take(24)
                            )
                        )
                    }
                }
                if (points.isEmpty()) points.add(ClickPoint(0.5, 0.5, 0L, "点位 1"))
                list.add(
                    ClickPreset(
                        id = obj.optString("id", "local_$i").ifBlank { "local_$i" },
                        userId = "local",
                        name = obj.optString("name", "本地方案").take(PresetBounds.MAX_NAME_LEN),
                        description = obj.optString("description", "").take(PresetBounds.MAX_DESC_LEN),
                        mode = ClickMode.fromRaw(obj.optString("mode", "SINGLE")).name,
                        intervalMs = obj.optLong("intervalMs", 100L)
                            .coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS),
                        pressDurationMs = obj.optLong("pressDurationMs", 35L)
                            .coerceIn(PresetBounds.MIN_PRESS_MS, PresetBounds.MAX_PRESS_MS),
                        randomOffsetPx = obj.optLong("randomOffsetPx", 12L)
                            .coerceIn(PresetBounds.MIN_OFFSET_PX, PresetBounds.MAX_OFFSET_PX),
                        randomIntervalJitterMs = obj.optLong("randomIntervalJitterMs", 15L)
                            .coerceIn(PresetBounds.MIN_JITTER_MS, PresetBounds.MAX_JITTER_MS),
                        stopMode = StopMode.fromRaw(obj.optString("stopMode", "INFINITE")).name,
                        stopDurationSec = obj.optLong("stopDurationSec", 60L)
                            .coerceIn(PresetBounds.MIN_STOP_SEC, PresetBounds.MAX_STOP_SEC),
                        stopCount = obj.optLong("stopCount", 200L)
                            .coerceIn(PresetBounds.MIN_STOP_COUNT, PresetBounds.MAX_STOP_COUNT),
                        antiDetectEnabled = obj.optBoolean("antiDetectEnabled", true),
                        favorite = obj.optBoolean("favorite", false),
                        points = points
                    )
                )
            }
            list.sortedByDescending { it.favorite }
        } catch (_: Exception) {
            when (val parsed = PresetJsonCodec.importPresets(raw, "local")) {
                is PresetImportResult.Success -> parsed.presets
                is PresetImportResult.Failure -> emptyList()
            }
        }
    }
}
