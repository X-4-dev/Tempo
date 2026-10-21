package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** A playlist's rules in brief: the fields its conditions use, in order, and how many conditions exclude. */
data class Summary(val fields: List<String>, val exclusions: Int)

object RulesSummary {
    private val EXCLUDING = setOf("isNot", "notContains", "notInPlaylist")
    private val GROUPS = setOf("all", "any")
    private val PLAYLIST_REFS = setOf("inPlaylist", "notInPlaylist")

    /** Works for any rules, not only those the form can show. */
    @JvmStatic
    fun of(rules: JsonObject?): Summary {
        val fields = mutableListOf<String>()
        var exclusions = 0

        fun walk(element: JsonElement) {
            val obj = element as? JsonObject ?: return
            obj.entrySet().forEach { (op, body) ->
                when {
                    op in GROUPS -> (body as? JsonArray)?.forEach(::walk)
                    op in EXCLUDING -> exclusions++
                    op in PLAYLIST_REFS -> Unit
                    body is JsonObject -> body.keySet().forEach { if (it !in fields) fields += it }
                }
            }
        }

        rules?.entrySet()?.filter { it.key in GROUPS }?.forEach { (_, children) -> (children as? JsonArray)?.forEach(::walk) }
        return Summary(fields, exclusions)
    }
}
