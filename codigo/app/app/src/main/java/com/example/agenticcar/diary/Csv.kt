package com.example.agenticcar.diary

import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import java.util.Locale

/**
 * Text that a spreadsheet in the language in use opens as is: semicolons and decimal commas in
 * Portuguese, commas and decimal points in English.
 */
object Csv {
    private val commaDecimals get() = Texts.language == Language.PORTUGUESE
    private val separator get() = if (commaDecimals) ';' else ','

    fun number(value: Double?, decimals: Int): String =
        if (value == null || !value.isFinite()) "" else String.format(Locale.ROOT, "%.${decimals}f", value).let { if (commaDecimals) it.replace('.', ',') else it }

    fun row(cells: List<String>): String = cells.joinToString(separator.toString(), postfix = "\n", transform = ::cell)

    private fun cell(text: String): String =
        if (text.any { it == separator || it == '"' || it == '\n' || it == '\r' }) "\"" + text.replace("\"", "\"\"") + "\"" else text
}

/**
 * Accepts "1.234,5", "1234,5" and "1234.5". With [grouped], "210.500" is an odometer reading of two
 * hundred thousand; without it, "5.999" is a price per litre. In English "1,234.5" and "210,500" are the
 * thousands, and a lone comma that cannot be one, as in "5,99", still counts as the decimal mark.
 */
fun parseDecimal(text: String, grouped: Boolean = false): Double? {
    val s = text.trim().replace(" ", "")
    if (s.isEmpty()) return null
    val normal = when {
        Texts.language == Language.ENGLISH && ENGLISH_THOUSANDS.matches(s) -> s.replace(",", "")
        ',' in s -> s.replace(".", "").replace(',', '.')
        grouped && Texts.language == Language.PORTUGUESE && Regex("""\d{1,3}(\.\d{3})+""").matches(s) -> s.replace(".", "")
        else -> s
    }
    return normal.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
}

private val ENGLISH_THOUSANDS = Regex("""\d{1,3}(,\d{3})+(\.\d+)?""")

/** A number for a text field, with the decimal mark of the language in use. */
fun decimalText(v: Double): String = v.toString().let { if (Texts.language == Language.PORTUGUESE) it.replace('.', ',') else it }
