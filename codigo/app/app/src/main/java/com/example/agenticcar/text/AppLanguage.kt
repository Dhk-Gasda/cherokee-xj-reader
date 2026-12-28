package com.example.agenticcar.text

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** The user's choice of language, kept on the phone. No choice means following the phone's language. */
object AppLanguage {
    private const val PREFS = "language"
    private const val KEY = "choice"

    private val _current = MutableStateFlow(Texts.language)

    /** The language in use, whether chosen or taken from the phone. */
    val current: StateFlow<Language> = _current.asStateFlow()

    fun choice(context: Context): Language? {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return Language.entries.firstOrNull { it.name == saved }
    }

    fun choose(context: Context, language: Language?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language?.name).apply()
        apply(context)
    }

    /** Puts the choice in force for texts, numbers and dates. Called again whenever Android may have reset the locale. */
    fun apply(context: Context): Language {
        // The system's own list: the app's default locale is the one changed here.
        val language = choice(context) ?: Language.forDevice(Resources.getSystem().configuration.locales[0])
        Texts.language = language
        AppUnits.apply(context)
        Locale.setDefault(language.locale)
        _current.value = language
        return language
    }

    /** [base] with the interface texts in the language in use. */
    fun wrap(base: Context): Context {
        val language = apply(base)
        // Only the locale is set, so that rotation, dark mode and font size keep following the phone.
        val change = Configuration().apply {
            fontScale = 0f
            setLocale(language.locale)
        }
        return base.createConfigurationContext(change)
    }
}
