package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.read.LocalMapping
import com.cappielloantonio.tempo.subsonic.models.Child

/** Runs a generator's rules over the local copy: the songs, in the rules' order (spec §11.1). Never on the main thread. */
object Generator {
    @JvmStatic
    fun songs(db: LibraryDatabase, form: RulesForm, libraryId: Int?, nowMs: Long): List<Child> {
        val rowids = ArrayList<Long>()
        val ids = ArrayList<String>()
        db.query(GeneratorQuery.build(form, libraryId, nowMs)).use { cursor ->
            while (cursor.moveToNext()) {
                rowids += cursor.getLong(0)
                ids += cursor.getString(1)
            }
        }
        if (rowids.isEmpty()) return emptyList()
        val byId = db.browseDao().songsByRowids(rowids, null).associateBy { it.id }
        return ids.mapNotNull { byId[it]?.let(LocalMapping::song) }
    }
}
