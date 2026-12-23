package com.teclingo.app

import android.content.Context
import android.content.SharedPreferences

/** Idiomas disponibles (código ML Kit → nombre). */
val LANGUAGES: List<Pair<String, String>> = listOf(
    "es" to "Español",
    "en" to "English",
    "pt" to "Português",
    "fr" to "Français",
    "de" to "Deutsch",
    "it" to "Italiano",
)

object Prefs {
    private const val FILE = "teclingo_prefs"
    private const val KEY_SOURCE = "source"
    private const val KEY_TARGET = "target"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun source(ctx: Context): String = sp(ctx).getString(KEY_SOURCE, "es") ?: "es"
    fun target(ctx: Context): String = sp(ctx).getString(KEY_TARGET, "en") ?: "en"

    fun swap(ctx: Context) {
        val source = source(ctx)
        val target = target(ctx)
        sp(ctx).edit().putString(KEY_SOURCE, target).putString(KEY_TARGET, source).apply()
    }

    /** El sistema no retiene el listener: quien llama debe guardar una referencia. */
    fun observe(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp(ctx).registerOnSharedPreferenceChangeListener(listener)

    fun setSource(ctx: Context, code: String) = sp(ctx).edit().putString(KEY_SOURCE, code).apply()
    fun setTarget(ctx: Context, code: String) = sp(ctx).edit().putString(KEY_TARGET, code).apply()
}
