package com.cappielloantonio.tempo.smartplaylist

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.database.AppDatabase
import com.cappielloantonio.tempo.database.dao.GeneratorDao
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.util.Preferences

/**
 * The signed-in login's generators, kept on this device (spec §10.1): others' are never shown or
 * read, and they stay through a logout. Blocking methods run off the main thread (DatabaseWorker).
 */
class GeneratorStore(private val dao: GeneratorDao, private val login: () -> Pair<String, String>?) {
    /** By name; empty when signed out. */
    fun live(): LiveData<List<GeneratorRow>> {
        val (server, user) = login() ?: return MutableLiveData(emptyList())
        return dao.live(server, user)
    }

    fun all(): List<GeneratorRow> {
        val (server, user) = login() ?: return emptyList()
        return dao.all(server, user)
    }

    /** Null when it is gone or belongs to another login. */
    fun get(id: Long): GeneratorRow? {
        val (server, user) = login() ?: return null
        return dao.get(id)?.takeIf { it.serverId == server && it.user == user }
    }

    /** The new generator's id; 0 when signed out (nothing is stored). */
    fun create(name: String, rules: String, refresh: GeneratorRefresh): Long {
        val (server, user) = login() ?: return 0
        return dao.insert(GeneratorRow(serverId = server, user = user, name = name, rules = rules, refresh = refresh.name))
    }

    // Each write sets only its own fields: a builder or rename holding an older copy of the row must
    // not put back what a generation stored since (and the other way round)

    fun edit(id: Long, name: String, rules: String, refresh: GeneratorRefresh) {
        if (get(id) != null) dao.edit(id, name, rules, refresh.name)
    }

    fun rename(id: Long, name: String) {
        if (get(id) != null) dao.rename(id, name)
    }

    fun delete(id: Long) {
        if (get(id) != null) dao.delete(id)
    }

    fun markGenerated(id: Long, atMs: Long) {
        if (get(id) != null) dao.markGenerated(id, atMs)
    }

    fun setWaiting(id: Long, waiting: Boolean) {
        if (get(id) != null) dao.setWaiting(id, waiting)
    }

    companion object {
        /** The store of the login signed in now; it keeps to that login, whichever thread it is used on. */
        @JvmStatic
        fun get(): GeneratorStore {
            val server = Preferences.getServerId()
            val user = Preferences.getUser()
            val login = if (server != null && user != null) server to user else null
            return GeneratorStore(AppDatabase.getInstance().generatorDao()) { login }
        }
    }
}
