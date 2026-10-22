package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.read.LocalMapping
import com.cappielloantonio.tempo.library.read.RandomSample
import com.cappielloantonio.tempo.subsonic.models.Child

/** Runs a generator's rules over the local copy: the songs, in the rules' order (spec §11.1). Never on the main thread. */
object Generator {
    @JvmStatic
    fun songs(db: LibraryDatabase, form: RulesForm, libraryId: Int?, nowMs: Long): List<Child> {
        when (val sample = GeneratorQuery.sample(form, libraryId, nowMs)) {
            is GeneratorQuery.Sample.AllSongs -> return RandomSample(db.browseDao()).songs(sample.limit, libraryId).map(LocalMapping::song)
            is GeneratorQuery.Sample.Keys -> return sampled(db, sample)
            null -> {}
        }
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

    /** The picked songs, shuffled again: they're read back in rowid or id order. */
    private fun sampled(db: LibraryDatabase, sample: GeneratorQuery.Sample.Keys): List<Child> {
        val keys = ArrayList<String>()
        db.query(sample.query).use { cursor -> while (cursor.moveToNext()) keys += cursor.getString(0) }
        if (keys.isEmpty()) return emptyList()
        val dao = db.browseDao()
        val rows = if (sample.byRowid) dao.songsByRowids(keys.map(String::toLong), null) else dao.songsByIds(keys)
        return rows.shuffled().map(LocalMapping::song)
    }
}
