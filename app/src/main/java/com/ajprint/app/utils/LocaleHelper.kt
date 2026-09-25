package com.ajprint.app.utils

import android.content.Context
import java.util.Locale

object LocaleHelper {
    private const val PREFS = "ajprint_locale_prefs"
    private const val KEY_LANG = "lang"

    const val ENGLISH = "en"
    const val HINDI = "hi"
    const val PUNJABI = "pa"

    fun getSavedLanguage(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, ENGLISH) ?: ENGLISH

    fun saveLanguage(context: Context, lang: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LANG, lang).apply()
    }

    fun nextLanguage(current: String): String = when (current) {
        ENGLISH -> HINDI
        HINDI -> PUNJABI
        else -> ENGLISH
    }

    fun displayName(lang: String): String = when (lang) {
        HINDI -> "हिंदी"
        PUNJABI -> "ਪੰਜਾਬੀ"
        else -> "English"
    }

    /** हर Activity के attachBaseContext में इसे कॉल करना है — नीचे BaseActivity देखें */
    fun wrapContext(context: Context): Context {
        val locale = Locale(getSavedLanguage(context))
        Locale.setDefault(locale)
        val config = context.resources.configuration
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
