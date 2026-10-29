package com.cappielloantonio.tempo.util

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.net.URI
import java.util.Base64

/**
 * The server's share links (`<server>/share/<id>`), which the manifest and the Share menu send to
 * MainActivity. The id is the share's, not a song's. getShares answers only the user's own shares
 * (an admin's: everyone's), so the songs come from the share's public page instead, which anyone
 * can open: Navidrome puts the share there as `window.__SHARE_INFO__ = "<json>"`, each track's id
 * a token whose payload names the song (`{"id":"<song id>","sid":"<share id>",...}`).
 */
object ShareLinks {
    private val SHARE_PATH = Regex("^/share/([A-Za-z0-9_-]+)/?$")
    // Up to the literal's opening quote only: a regex over the literal itself recurses once a
    // character and overflows the stack on a large share (stringLiteral reads it instead)
    private val SHARE_INFO = Regex("""__SHARE_INFO__\s*=\s*"""")
    private val PLAIN_ID = Regex("^[A-Za-z0-9_-]+$")
    private val LINK = Regex("""https?://\S+""")

    /** A share as its public page tells it: the songs' ids in the share's order. */
    class SharePage(val description: String?, val songIds: List<String>)

    /** The share id of a link's path, or null when the path isn't a share page. */
    @JvmStatic
    fun shareId(path: String?): String? = path?.let { SHARE_PATH.matchEntire(it)?.groupValues?.get(1) }

    /** The share id of the first link in shared text (the Share menu's), or null when none is a share. */
    @JvmStatic
    fun shareIdInText(text: String?): String? = text?.let { LINK.findAll(it) }
        ?.firstNotNullOfOrNull { shareId(runCatching { URI(it.value).path }.getOrNull()) }

    /** The share on a share page's HTML, or null when the page holds none. */
    @JvmStatic
    fun parsePage(html: String?): SharePage? {
        if (html == null) return null
        val start = SHARE_INFO.find(html)?.range?.last ?: return null
        val literal = stringLiteral(html, start) ?: return null
        return try {
            val info = JsonParser.parseString(JsonParser.parseString(literal).asString).asJsonObject
            val ids = info.getAsJsonArray("tracks")?.mapNotNull { songId(it.asJsonObject.get("id").text()) }.orEmpty()
            SharePage(info.get("description").text(), ids)
        } catch (e: RuntimeException) {
            null
        }
    }

    // The string literal whose opening quote is at [open], quotes included; null when it never closes
    private fun stringLiteral(text: String, open: Int): String? {
        var i = open + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '"' -> return text.substring(open, i + 1)
                else -> i++
            }
        }
        return null
    }

    /** The song id in a share page's track id: a token's payload names it; a plain id is itself. */
    @JvmStatic
    fun songId(trackId: String?): String? {
        if (trackId == null) return null
        val parts = trackId.split('.')
        if (parts.size != 3) return trackId.takeIf { PLAIN_ID.matches(it) }
        return try {
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            JsonParser.parseString(payload).asJsonObject.get("id").text()
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun JsonElement?.text(): String? = this?.takeUnless { it.isJsonNull }?.asString
}
