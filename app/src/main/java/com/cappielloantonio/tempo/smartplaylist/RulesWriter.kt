package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

/** The form as Navidrome rules (spec §5): always one top-level `all`. */
object RulesWriter {
    /** The top-level keys the form decides; any other key of a playlist's rules is kept as it was. */
    @JvmField
    val CONTROLLED = setOf("all", "any", "sort", "order", "limit", "limitPercent", "refreshDelay")

    /** The rules for [form]; top-level keys of [kept] that Tempo doesn't control are copied over unchanged. */
    @JvmStatic
    @JvmOverloads
    fun write(form: RulesForm, kept: JsonObject? = null): JsonObject {
        val all = JsonArray()
        form.cards.forEach { card -> conditions(card).forEach(all::add) }

        return JsonObject().apply {
            add("all", all)
            form.order.sort?.let { addProperty("sort", it) }
            form.limit?.let { addProperty("limit", it) }
            form.refresh.delay?.let { addProperty("refreshDelay", it) }
            kept?.entrySet()?.filter { it.key !in CONTROLLED }?.forEach { add(it.key, it.value.deepCopy()) }
        }
    }

    /** Trimmed, without blanks or exact repeats: the server matches values exactly. */
    @JvmStatic
    fun clean(values: List<String>): List<String> = values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun conditions(card: Card): List<JsonObject> {
        val key = SmartFields.serverKey(card.field.key)
        return when (val value = card.value) {
            null -> emptyList()
            is CardValue.Texts -> {
                val values = clean(value.values)
                when {
                    values.isEmpty() -> emptyList()
                    card.match == Match.IS_NONE_OF -> values.map { condition("isNot", key, JsonPrimitive(it)) }
                    values.size == 1 -> listOf(condition("is", key, JsonPrimitive(values[0])))
                    else -> listOf(JsonObject().apply {
                        add("any", JsonArray().apply { values.forEach { add(condition("is", key, JsonPrimitive(it))) } })
                    })
                }
            }
            is CardValue.Text -> value.value.trim().takeIf { it.isNotEmpty() }?.let { listOf(condition(card.match.op!!, key, JsonPrimitive(it))) } ?: emptyList()
            is CardValue.Number -> {
                val number = when (card.match) {
                    Match.AT_LEAST -> value.value - 1
                    Match.AT_MOST -> value.value + 1
                    else -> value.value
                }
                listOf(condition(card.match.op!!, key, JsonPrimitive(number)))
            }
            is CardValue.Range -> listOf(condition(card.match.op!!, key, JsonArray().apply {
                add(minOf(value.from, value.to))
                add(maxOf(value.from, value.to))
            }))
            is CardValue.Date -> listOf(condition(card.match.op!!, key, JsonPrimitive(value.value.toString())))
            is CardValue.Bool -> listOf(condition(card.match.op!!, key, JsonPrimitive(value.value)))
        }
    }

    private fun condition(op: String, key: String, value: JsonElement) = JsonObject().apply {
        add(op, JsonObject().apply { add(key, value) })
    }
}
