package com.roktobondhu.app.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

object LocaleManager {
    private const val PREFS = "rokto_language"
    private const val KEY_LANGUAGE = "language"
    const val ENGLISH = "en"
    const val BANGLA = "bn"

    fun applySavedLocale(context: Context) {
        val language = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        if (language != null) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
        }
    }

    fun currentLanguage(context: Context): String {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        if (saved != null) return saved
        return if (context.resources.configuration.locales[0].language == BANGLA) BANGLA else ENGLISH
    }

    fun toggle(context: Context) {
        setLanguage(context, if (currentLanguage(context) == BANGLA) ENGLISH else BANGLA)
    }

    fun setLanguage(context: Context, language: String) {
        require(language == ENGLISH || language == BANGLA)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_LANGUAGE, language).apply()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
    }
}