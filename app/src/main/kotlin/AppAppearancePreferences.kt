package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.AppAction
import io.github.fpqc.doxa.shared.DoxaThemeSeed
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

private const val KEY_APP_THEME_MODE = "app_theme_mode"
private const val KEY_APP_CONTRAST_OPTION = "app_contrast_option"
private const val KEY_APP_DYNAMIC_COLOR = "app_dynamic_color"
private const val KEY_APP_SEED_COLOR = "app_seed_color"
private const val KEY_APP_TEXT_DIM_FACTOR = "app_text_dim_factor"
private const val KEY_APP_TEXT_DIM_FACTOR_LIGHT = "app_text_dim_factor_light"
private const val KEY_APP_TEXT_DIM_FACTOR_DARK = "app_text_dim_factor_dark"
private const val KEY_APP_FONT_KIND = "app_font_kind"
private const val KEY_APP_FONT_CUSTOM_ID = "app_font_custom_id"
private const val KEY_CUSTOM_APP_THEMES = "custom_app_themes"

internal fun SharedPreferences.readAppAppearance() = AppAppearanceState(
    themeMode = try {
        AppThemeMode.valueOf(getString(KEY_APP_THEME_MODE, AppThemeMode.SYSTEM.name) ?: AppThemeMode.SYSTEM.name)
    } catch (_: Exception) { AppThemeMode.SYSTEM },
    contrastOption = try {
        AppContrastOption.valueOf(getString(KEY_APP_CONTRAST_OPTION, AppContrastOption.STANDARD.name) ?: AppContrastOption.STANDARD.name)
    } catch (_: Exception) { AppContrastOption.STANDARD },
    textDimFactorLight = getFloat(KEY_APP_TEXT_DIM_FACTOR_LIGHT, getFloat(KEY_APP_TEXT_DIM_FACTOR, 1.0f)),
    textDimFactorDark = getFloat(KEY_APP_TEXT_DIM_FACTOR_DARK, getFloat(KEY_APP_TEXT_DIM_FACTOR, 1.0f)),
    seedColor = when {
        contains(KEY_APP_SEED_COLOR) -> Color(getInt(KEY_APP_SEED_COLOR, 0))
        getBoolean(KEY_APP_DYNAMIC_COLOR, false) -> null
        else -> DoxaThemeSeed
    },
    fontPreference = loadAppFontPreference(this),
    customThemes = loadCustomAppThemes(this),
)

private fun loadCustomAppThemes(prefs: SharedPreferences): List<CustomAppTheme> {
    val jsonString = prefs.getString(KEY_CUSTOM_APP_THEMES, "[]") ?: "[]"
    val themes = mutableListOf<CustomAppTheme>()
    try {
        val jsonArray = JSONArray(jsonString)
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            themes.add(
                CustomAppTheme(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    seedColor = Color(obj.getInt("seedColor"))
                )
            )
        }
    } catch (e: Exception) {
        Timber.e(e, "Failed to parse custom app themes")
    }
    return themes
}

private fun loadAppFontPreference(prefs: SharedPreferences): AppFontPreference {
    val kind = try {
        AppFontPreferenceKind.valueOf(
            prefs.getString(KEY_APP_FONT_KIND, AppFontPreferenceKind.SYSTEM.name)
                ?: AppFontPreferenceKind.SYSTEM.name
        )
    } catch (_: Exception) {
        AppFontPreferenceKind.SYSTEM
    }
    return AppFontPreference(
        kind = kind,
        customFontId = prefs.getString(KEY_APP_FONT_CUSTOM_ID, null)
    ).sanitized()
}

/** Persist the reduced values so clamping, font validation and seed selection survive restart. */
internal fun SharedPreferences.saveAppearanceChange(action: AppAction, state: AppAppearanceState) = edit {
    when (action) {
        is AppAction.AppFontPreferenceChanged -> {
            putString(KEY_APP_FONT_KIND, state.fontPreference.kind.name)
            val id = state.fontPreference.customFontId
            if (id == null) remove(KEY_APP_FONT_CUSTOM_ID) else putString(KEY_APP_FONT_CUSTOM_ID, id)
        }
        is AppAction.AppThemeChanged -> putString(KEY_APP_THEME_MODE, state.themeMode.name)
        is AppAction.AppContrastChanged -> putString(KEY_APP_CONTRAST_OPTION, state.contrastOption.name)
        is AppAction.AppTextDimFactorLightChanged -> putFloat(KEY_APP_TEXT_DIM_FACTOR_LIGHT, state.textDimFactorLight)
        is AppAction.AppTextDimFactorDarkChanged -> putFloat(KEY_APP_TEXT_DIM_FACTOR_DARK, state.textDimFactorDark)
        is AppAction.AppSeedColorChanged -> writeSeed(state.seedColor)
        is AppAction.CustomAppThemeAdded, is AppAction.CustomAppThemeDeleted -> {
            val themes = JSONArray()
            for (theme in state.customThemes) {
                themes.put(JSONObject().apply {
                    put("id", theme.id)
                    put("name", theme.name)
                    put("seedColor", theme.seedColor.toArgb())
                })
            }
            putString(KEY_CUSTOM_APP_THEMES, themes.toString())
            writeSeed(state.seedColor)
        }
        else -> error("Expected an appearance change")
    }
}

private fun SharedPreferences.Editor.writeSeed(seed: Color?) {
    if (seed == null) {
        putBoolean(KEY_APP_DYNAMIC_COLOR, true)
        remove(KEY_APP_SEED_COLOR)
    } else {
        putInt(KEY_APP_SEED_COLOR, seed.toArgb())
    }
}
