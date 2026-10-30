package com.cappielloantonio.tempo.util

/**
 * The "Low security" login (removed 2026-10-30) saved the password as "enc:" and the hex of each
 * character, and sent it as is. Logins now always send a token made from the plain password, so
 * those saved passwords are turned back into plain text, or they would fail after the update.
 */
object LegacyPassword {
    private const val PREFIX = "enc:"

    /**
     * The plain password for an "enc:" one; anything else, or one that doesn't decode to printable
     * characters (two hex digits each), comes back unchanged.
     */
    @JvmStatic
    fun plain(password: String?): String? {
        if (password == null || !password.startsWith(PREFIX)) return password
        val hex = password.substring(PREFIX.length)
        if (hex.isEmpty() || hex.length % 2 != 0) return password

        val plain = StringBuilder(hex.length / 2)
        for (i in hex.indices step 2) {
            val code = hex.substring(i, i + 2).toIntOrNull(16) ?: return password
            if (code < 0x20) return password
            plain.append(code.toChar())
        }
        return plain.toString()
    }
}
