package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** One line of a rule's outline: a group ("all"/"any") or a condition (field, operator, value as text). */
data class OutlineLine(val depth: Int, val group: String?, val field: String?, val op: String?, val value: String?)

/**
 * A playlist's rules as the builder sees them: [form] when every part fits it, else null and only the
 * [outline] is shown. [kept] holds the top-level keys the form doesn't show, plus the original `sort` and
 * `order`, so a save can write them back.
 */
class RulesReadout(val form: RulesForm?, val outline: List<OutlineLine>, val kept: JsonObject)

/** Navidrome rules read back into the form; accepts exactly the shapes [RulesWriter] writes (spec §5). */
object RulesReader {
    private val GROUPS = setOf("all", "any")

    @JvmStatic
    fun read(rules: JsonObject?): RulesReadout {
        if (rules == null) return RulesReadout(RulesForm(emptyList(), Order.SERVER, null, Refresh.DEFAULT), emptyList(), JsonObject())

        val kept = JsonObject()
        rules.entrySet()
            .filter { it.key !in RulesWriter.CONTROLLED || it.key == "sort" || it.key == "order" }
            .forEach { kept.add(it.key, it.value.deepCopy()) }

        val outline = mutableListOf<OutlineLine>()
        rules.entrySet().filter { it.key in GROUPS }.forEach { (group, children) -> outlineGroup(group, children, 0, outline) }

        return RulesReadout(formOf(rules), outline, kept)
    }

    /**
     * A generator's stored rules as the form: no refresh (the generator's own setting), the limit
     * capped at [MAX_LIMIT]. Tempo writes them, so only a corrupted row doesn't fit: it reads as [RulesForm.NEW].
     */
    @JvmStatic
    fun readGenerator(json: String): RulesForm {
        val rules = try {
            com.google.gson.JsonParser.parseString(json) as? JsonObject
        } catch (e: com.google.gson.JsonParseException) {
            null
        } ?: return RulesForm.NEW
        val form = read(rules).form ?: return RulesForm.NEW
        return form.copy(refresh = Refresh.DEFAULT, limit = form.limit?.coerceAtMost(MAX_LIMIT))
    }

    // ---- The form -----------------------------------------------------------------------------

    private fun formOf(rules: JsonObject): RulesForm? {
        if (rules.has("any") || rules.has("limitPercent")) return null
        val all = rules["all"] as? JsonArray ?: return null

        val cards = mutableListOf<Card>()
        for (child in all) {
            val card = cardOf(child) ?: return null
            val merged = if (card.match == Match.IS_NONE_OF) {
                cards.indexOfFirst { it.field == card.field && it.match == Match.IS_NONE_OF }.takeIf { it >= 0 }
            } else null
            if (merged != null) {
                val earlier = cards[merged]
                cards[merged] = earlier.copy(value = CardValue.Texts((earlier.value as CardValue.Texts).values + (card.value as CardValue.Texts).values))
            } else {
                cards += card
            }
        }

        val order = orderOf(rules) ?: return null
        val limit = when (val value = rules["limit"]) {
            null -> null
            else -> integral(value)?.takeIf { it in 1..Int.MAX_VALUE }?.toInt() ?: return null
        }
        val refresh = when (val value = rules["refreshDelay"]) {
            null -> Refresh.DEFAULT
            else -> (value as? JsonPrimitive)?.takeIf { it.isString }?.let { Refresh(it.asString) } ?: return null
        }
        return RulesForm(cards, order, limit, refresh)
    }

    private fun cardOf(element: JsonElement): Card? {
        val condition = single(element) ?: return null
        val (op, body) = condition

        if (op == "any") {
            val children = (body as? JsonArray)?.map { single(it) ?: return null } ?: return null
            if (children.isEmpty() || children.any { it.first != "is" }) return null
            val pairs = children.map { single(it.second) ?: return null }
            val field = SmartFields.byKey(pairs[0].first) ?: return null
            if (Match.IS_ANY_OF !in field.matches || pairs.any { SmartFields.byKey(it.first) !== field }) return null
            return Card(field, Match.IS_ANY_OF, CardValue.Texts(pairs.map { string(it.second) ?: return null }))
        }

        val (key, value) = single(body) ?: return null
        val field = SmartFields.byKey(key) ?: return null
        return when {
            op == "is" && Match.IS_ANY_OF in field.matches -> Card(field, Match.IS_ANY_OF, CardValue.Texts(listOf(string(value) ?: return null)))
            op == "isNot" && Match.IS_NONE_OF in field.matches -> Card(field, Match.IS_NONE_OF, CardValue.Texts(listOf(string(value) ?: return null)))
            else -> {
                val match = field.matches.singleOrNull { it.op == op } ?: return null
                Card(field, match, valueOf(field.kinds.getValue(match), match, value) ?: return null)
            }
        }
    }

    private fun valueOf(kind: ValueKind, match: Match, value: JsonElement): CardValue? = when (kind) {
        ValueKind.TEXT -> string(value)?.let { CardValue.Text(it) }
        ValueKind.CHIPS -> string(value)?.let { CardValue.Texts(listOf(it)) }
        ValueKind.NUMBER, ValueKind.DAYS, ValueKind.DURATION -> integral(value)?.let { CardValue.Number(it) }
        ValueKind.STARS -> integral(value)?.let {
            val stars = when (match) {
                Match.AT_LEAST -> it + 1
                Match.AT_MOST -> it - 1
                else -> it
            }
            if (stars in 0..5) CardValue.Number(stars) else null
        }
        ValueKind.RANGE, ValueKind.DURATION_RANGE -> (value as? JsonArray)?.takeIf { it.size() == 2 }?.let { pair ->
            val from = integral(pair[0]) ?: return null
            val to = integral(pair[1]) ?: return null
            CardValue.Range(from, to)
        }
        ValueKind.DATE -> string(value)?.let {
            try {
                CardValue.Date(LocalDate.parse(it))
            } catch (e: DateTimeParseException) {
                null
            }
        }
        ValueKind.BOOLEAN -> (value as? JsonPrimitive)?.takeIf { it.isBoolean }?.let { CardValue.Bool(it.asBoolean) }
    }

    /** The order the playlist plays in: `sort` with a top-level `order: desc` reversing it. */
    private fun orderOf(rules: JsonObject): Order? {
        val sortValue = rules["sort"] ?: return Order.SERVER
        var sort = string(sortValue)?.trim()?.lowercase()?.removePrefix("+") ?: return null
        if (sort.isEmpty()) return Order.SERVER
        if (',' in sort) return null
        if (rules["order"]?.let(::string)?.trim()?.lowercase() == "desc" && sort != "random") {
            sort = if (sort.startsWith("-")) sort.substring(1) else "-$sort"
        }
        return Order.bySort(sort)
    }

    // ---- The outline --------------------------------------------------------------------------

    private fun outlineGroup(group: String, children: JsonElement, depth: Int, into: MutableList<OutlineLine>) {
        into += OutlineLine(depth, group, null, null, null)
        (children as? JsonArray)?.forEach { outlineOf(it, depth + 1, into) } ?: run { into += OutlineLine(depth + 1, null, null, null, children.toString()) }
    }

    private fun outlineOf(element: JsonElement, depth: Int, into: MutableList<OutlineLine>) {
        val condition = single(element)
        if (condition != null && condition.first in GROUPS) {
            outlineGroup(condition.first, condition.second, depth, into)
            return
        }
        val leaf = condition?.second?.let(::single)
        if (condition != null && leaf != null) {
            into += OutlineLine(depth, null, leaf.first, condition.first, text(leaf.second))
        } else {
            into += OutlineLine(depth, null, null, null, element.toString())
        }
    }

    // ---- JSON ---------------------------------------------------------------------------------

    /** The one key and value of a one-entry object, else null. */
    private fun single(element: JsonElement): Pair<String, JsonElement>? {
        val obj = element as? JsonObject ?: return null
        if (obj.size() != 1) return null
        return obj.entrySet().first().let { it.key to it.value }
    }

    private fun string(element: JsonElement): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.asString

    private fun integral(element: JsonElement): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isNumber) return null
        return try {
            BigDecimal(primitive.asString).longValueExact()
        } catch (e: ArithmeticException) {
            null
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun text(element: JsonElement): String = string(element) ?: element.toString()
}
