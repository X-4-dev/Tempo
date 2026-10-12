package com.cappielloantonio.tempo.subsonic.utils

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import java.lang.reflect.Type
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// This adapter handles Date objects, returning null if the JSON string is empty or unparsable.
class EmptyDateTypeAdapter : JsonDeserializer<Date> {

    @Throws(JsonParseException::class)
    override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): Date? {
        return parse(json.asString)
    }

    companion object {
        // date, time, optional fraction of any length, optional zone (Z, +hh, +hhmm, +hh:mm)
        private val ISO_DATE_TIME = Regex(
            """^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})(?:\.(\d+))?(Z|[+-]\d{2}(?::?\d{2})?)?$"""
        )

        // SimpleDateFormat is not thread safe, and Retrofit parses responses on several OkHttp threads at once
        // (ThreadLocal.withInitial needs API 26)
        private val dateTimeFormat = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
        }
        private val dateFormat = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() =
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        }

        /**
         * Parses the ISO 8601 dates Subsonic servers send. Navidrome sends nanoseconds
         * ("...:09.123456789Z"); SimpleDateFormat would read all nine digits as milliseconds and
         * move the date by up to 11 days, so the fraction is cut (or padded) to milliseconds first.
         * A time without a zone is taken as UTC.
         */
        @JvmStatic
        fun parse(value: String?): Date? {
            val text = value?.trim()
            if (text.isNullOrEmpty()) return null

            val match = ISO_DATE_TIME.matchEntire(text)
            return try {
                if (match == null) {
                    dateFormat.get()!!.parse(text)
                } else {
                    val (date, time, fraction, zone) = match.destructured
                    val millis = fraction.take(3).padEnd(3, '0')
                    dateTimeFormat.get()!!.parse("${date}T$time.$millis${normalizeZone(zone)}")
                }
            } catch (e: ParseException) {
                null
            }
        }

        private fun normalizeZone(zone: String): String = when {
            zone.isEmpty() || zone == "Z" -> "+0000"
            zone.length == 3 -> zone + "00"
            else -> zone.replace(":", "")
        }
    }
}
