package com.cappielloantonio.tempo.search

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Where a long scope list waits while the search that uses it is open (code review 2026-10-29): a
 * playlist's thousands of ids in the navigation arguments, the back stack's saved state and the
 * filter sheet's would pass Android's 1 MB limit for saved state and crash the app on its way to the
 * background. A list longer than [INLINE] goes to a file in the cache; the scope keeps the file's
 * name. The newest [KEEP] files are kept; a scope whose file has gone (the cache cleared) is dropped,
 * and the search looks everywhere.
 */
object ScopeStore {
    /** Ids a scope keeps in the arguments themselves (about 12 kB). */
    const val INLINE = 500

    const val KEEP = 20

    private const val DIR = "search_scopes"
    private val NAME = Regex("[0-9a-f-]{36}")

    /** [scope] fit for arguments: a long list written to a file, the scope holding its name. */
    @JvmStatic
    fun slim(context: Context, scope: SearchScope?): SearchScope? {
        if (scope == null || scope.ids.size <= INLINE) return scope
        val dir = File(context.cacheDir, DIR)
        val name = UUID.randomUUID().toString()
        return try {
            dir.mkdirs()
            File(dir, name).writeText(scope.ids.joinToString("\n"))
            prune(dir)
            scope.copy(ids = emptyList(), stored = name)
        } catch (e: IOException) {
            // No room in the cache: the list goes as it is, as it always did
            scope
        }
    }

    /** [scope] with a stored list read back; null when its file has gone. Small and inline scopes come back as they are. */
    @JvmStatic
    fun resolve(context: Context, scope: SearchScope?): SearchScope? {
        val name = scope?.stored ?: return scope
        if (scope.ids.isNotEmpty()) return scope
        if (!NAME.matches(name)) return null
        val file = File(File(context.cacheDir, DIR), name)
        return try {
            if (!file.isFile) null else scope.copy(ids = file.readLines().filter { it.isNotEmpty() })
        } catch (e: IOException) {
            null
        }
    }

    private fun prune(dir: File) {
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
    }
}
