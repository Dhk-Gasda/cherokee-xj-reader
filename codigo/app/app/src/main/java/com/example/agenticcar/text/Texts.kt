package com.example.agenticcar.text

import java.util.Locale

/** A language the app can speak. Portuguese is the one the texts are written in. */
enum class Language(val tag: String, val label: String) {
    PORTUGUESE("pt-BR", "Português"),
    ENGLISH("en", "English");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        /** The language for a phone set to [device]: Portuguese for any kind of Portuguese, English for everyone else. */
        fun forDevice(device: Locale): Language = if (device.language == "pt") PORTUGUESE else ENGLISH
    }
}

/**
 * The language in use, for the texts that live in the code. Those in the interface files come from
 * `res/values` and `res/values-en`, and both follow the same choice.
 */
object Texts {
    @Volatile var language: Language = Language.PORTUGUESE

    val locale: Locale get() = language.locale

    /** To add a language: a table like [ENGLISH], one more entry in [Language] and a `values-xx` folder. */
    fun table(language: Language): Map<String, String>? = when (language) {
        Language.PORTUGUESE -> null
        Language.ENGLISH -> ENGLISH
    }

    /** Puts [args] in the places marked {0}, {1}... Text inside an argument is never taken for a mark. */
    internal fun fill(text: String, args: Array<out Any?>): String {
        if (args.isEmpty()) return text
        return MARK.replace(text) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }
    }

    private val MARK = Regex("""\{(\d)\}""")
}

/**
 * [text], written in Portuguese, in the language in use. A text without a translation comes back as it
 * is, which is also what happens to anything the user typed.
 */
fun tr(text: String, vararg args: Any?): String =
    Texts.fill(Texts.table(Texts.language)?.get(text) ?: text, args)

/** Something built out of translated texts, built again when the language changes. */
class PerLanguage<T : Any>(private val build: () -> T) {
    @Volatile private var current: Pair<Language, T>? = null

    operator fun getValue(owner: Any?, property: Any?): T {
        val language = Texts.language
        current?.let { (built, value) -> if (built == language) return value }
        return build().also { current = language to it }
    }
}
