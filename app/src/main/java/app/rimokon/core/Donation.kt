package app.rimokon.core

import java.util.Currency
import java.util.Locale

object Donation {
    const val KOFI = "https://ko-fi.com/damsmcfly"

    /** What PayPal can send abroad: those which only work within their own country are left out. */
    private val currencies = setOf(
        "AUD", "CAD", "CZK", "DKK", "EUR", "HKD", "HUF", "ILS", "JPY", "MXN", "TWD", "NZD",
        "NOK", "PHP", "PLN", "GBP", "SGD", "SEK", "CHF", "THB", "USD"
    )

    /** PayPal's link has to name a currency, so it is the one of the user's region if possible. */
    fun paypal(locale: Locale): String =
        "https://www.paypal.com/cgi-bin/webscr?cmd=_donations&business=daaams%40laposte.net" +
            "&currency_code=${currency(locale)}&item_name=Rimokon%20beer%20fund"

    fun currency(locale: Locale): String =
        // Fails for locales without a country
        runCatching { Currency.getInstance(locale)?.currencyCode }.getOrNull()?.takeIf { it in currencies } ?: "EUR"
}
