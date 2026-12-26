package com.yehorsk.medicalplatformbackend.common.i18n

import org.springframework.context.MessageSource
import org.springframework.context.MessageSourceResolvable
import java.util.Locale

/**
 * A text from lang/messages*.properties that is translated only when it is sent to the client.
 * In JSON it is written as a plain string, see [LocalizedTextModule].
 * An argument can itself be a LocalizedText, e.g. a weekday name.
 */
data class LocalizedText(
    val key: String,
    val args: List<Any> = emptyList()
) : MessageSourceResolvable {

    override fun getCodes(): Array<String> = arrayOf(key)

    override fun getArguments(): Array<Any> = args.toTypedArray()

    companion object {
        val EMPTY = LocalizedText("")
    }
}

fun localized(key: String, vararg args: Any) = LocalizedText(key, args.toList())

fun MessageSource.resolve(text: LocalizedText, locale: Locale): String =
    if (text == LocalizedText.EMPTY) "" else getMessage(text, locale)
