package com.example.agenticcar.text

import java.util.Currency
import java.util.Locale

/** How figures are shown. Everything is stored, compared and sent to Claude in metric units. */
enum class UnitSystem {
    METRIC,
    IMPERIAL;

    val label: String get() = if (this == METRIC) tr("Métrico") else tr("Imperial")

    companion object {
        /** The countries that measure roads in miles and temperature in Fahrenheit. */
        private val IMPERIAL_COUNTRIES = setOf("US", "LR", "PR", "GU", "VI", "AS", "MP", "BS", "BZ", "KY")

        fun forDevice(device: Locale): UnitSystem = if (device.country in IMPERIAL_COUNTRIES) IMPERIAL else METRIC
    }
}

/** The units in use and the country, which decides the currency and the petrol. Gallons are the American ones. */
object Units {
    private class Imperial(val unit: String, val factor: Double, val offset: Double = 0.0, val extraDecimals: Int = 0)

    @Volatile var system: UnitSystem = UnitSystem.METRIC

    /** Where the phone or computer says it is, whatever the language of the app. Empty when it does not say. */
    @Volatile var country: String = "BR"

    private const val KM_PER_MILE = 1.609344
    private const val LITRES_PER_GALLON = 3.785411784

    private val imperial = mapOf(
        "km" to Imperial("mi", 1 / KM_PER_MILE),
        "km/h" to Imperial("mph", 1 / KM_PER_MILE),
        "m" to Imperial("ft", 1 / 0.3048),
        "°C" to Imperial("°F", 1.8, 32.0),
        "kPa" to Imperial("psi", 1 / 6.894757293, extraDecimals = 1),
        "L" to Imperial("gal", 1 / LITRES_PER_GALLON),
        "L/h" to Imperial("gal/h", 1 / LITRES_PER_GALLON),
        "km/L" to Imperial("mpg", LITRES_PER_GALLON / KM_PER_MILE),
        // Of a price: money per litre.
        "/L" to Imperial("/gal", LITRES_PER_GALLON),
    )

    private fun of(unit: String): Imperial? = if (system == UnitSystem.IMPERIAL) imperial[unit] else null

    /** The unit shown in place of the metric [unit]; units that are the same everywhere come back as they are. */
    fun name(unit: String): String = of(unit)?.unit ?: unit

    /** [value], in the metric [unit], as it is shown. */
    fun shown(value: Double, unit: String): Double = of(unit)?.let { value * it.factor + it.offset } ?: value

    /** The way back: a figure the user typed, in the metric [unit]. */
    fun metric(shown: Double, unit: String): Double = of(unit)?.let { (shown - it.offset) / it.factor } ?: shown

    /** Decimals that show as much as [decimals] did in the metric [unit]. */
    fun decimals(decimals: Int, unit: String): Int = decimals + (of(unit)?.extraDecimals ?: 0)

    /** The converted figure alone. */
    fun number(value: Double, unit: String, decimals: Int = 0, locale: Locale = Locale.getDefault()): String =
        String.format(locale, "%,.${decimals(decimals, unit)}f", shown(value, unit)).let { if (it.trimStart('-').all { c -> c == '0' }) "0" else it }

    /** The converted figure and its unit. */
    fun text(value: Double, unit: String, decimals: Int = 0, locale: Locale = Locale.getDefault()): String =
        number(value, unit, decimals, locale) + " " + name(unit)

    /** The symbol of the country's money, or nothing when the country is unknown. */
    val currency: String
        get() = runCatching { Currency.getInstance(Locale.Builder().setRegion(country).build())?.getSymbol(Texts.locale) }.getOrNull().orEmpty()

    /** " (R$)", for a label; nothing when the currency is unknown. */
    val currencyNote: String get() = currency.let { if (it.isEmpty()) "" else " ($it)" }

    fun money(value: Double, decimals: Int = 2): String {
        val symbol = currency
        return symbol + (if (symbol.length > 1) " " else "") + String.format(Texts.locale, "%,.${decimals}f", value)
    }
}
