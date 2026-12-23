package com.example.semanticreader.util

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import com.example.semanticreader.R

enum class AppTheme(
    val key: String,
    val styleRes: Int,
    @StringRes val labelRes: Int
) {
    OCEAN("ocean", R.style.Theme_SemanticReader_Ocean, R.string.theme_ocean),
    AURORA("aurora", R.style.Theme_SemanticReader_Aurora, R.string.theme_aurora),
    EMERALD("emerald", R.style.Theme_SemanticReader_Emerald, R.string.theme_emerald),
    ROSE("rose", R.style.Theme_SemanticReader_Rose, R.string.theme_rose);

    companion object {
        fun fromKey(key: String?): AppTheme {
            return entries.firstOrNull { it.key == key } ?: OCEAN
        }
    }
}

object AppSettings {
    private const val PREFS_NAME = "semantic_reader_settings"
    private const val KEY_THEME = "theme"
    private const val KEY_LANGUAGE = "language"

    fun applySavedTheme(activity: Activity) {
        activity.setTheme(getSavedTheme(activity).styleRes)
    }

    fun getSavedTheme(context: Context): AppTheme {
        val key = prefs(context).getString(KEY_THEME, AppTheme.OCEAN.key)
        return AppTheme.fromKey(key)
    }

    fun saveTheme(context: Context, theme: AppTheme) {
        prefs(context).edit().putString(KEY_THEME, theme.key).apply()
    }

    fun applySavedLanguage(context: Context) {
        val tag = getSavedLanguage(context)
        if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != tag) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    fun getSavedLanguage(context: Context): String {
        return prefs(context).getString(KEY_LANGUAGE, defaultLanguage(context)) ?: defaultLanguage(context)
    }

    fun saveLanguage(context: Context, languageTag: String) {
        prefs(context).edit().putString(KEY_LANGUAGE, languageTag).apply()
    }

    @ColorInt
    fun resolveThemeColor(context: Context, @AttrRes attr: Int): Int {
        val typedValue = TypedValue()
        context.theme.resolveAttribute(attr, typedValue, true)
        return if (typedValue.resourceId != 0) {
            ContextCompat.getColor(context, typedValue.resourceId)
        } else {
            typedValue.data
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun defaultLanguage(context: Context): String {
        val deviceLanguage = context.resources.configuration.locales[0]?.language
        return if (deviceLanguage == "ru") "ru" else "en"
    }
}
