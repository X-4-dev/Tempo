package com.cappielloantonio.tempo.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Version 1.0.0's rule for the app database: it has no destructive fallback, so every version after
 * the release baseline must have a migration from the one before it. The current version is the
 * newest schema Room exported (it writes one per version at compile time).
 */
class AppDatabaseBaselineTest {
    private val baseline = 19

    // Gradle runs unit tests from the module folder (app/); another working directory finds no schemas
    private fun exportedVersions(): List<Int> {
        val folder = File("schemas/com.cappielloantonio.tempo.database.AppDatabase")
        val files = folder.listFiles()
        assertTrue("no exported schemas at ${folder.absolutePath}: run the tests from app/", !files.isNullOrEmpty())
        return files!!.mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }
    }

    @Test
    fun theBaselineSchemaIsExported() {
        assertTrue("schema $baseline.json missing", baseline in exportedVersions())
    }

    // DATA-2 (v1 review): Room rewrites N.json at compile time for the current version. The queue,
    // download and chronology tables take their columns from the network model Child, and playlist is
    // the network model Playlist: a field added to either without a new version would rewrite 19.json
    // in place, every other test would still pass, and every updated install would fail to open its
    // database ("Room cannot verify the data integrity"). The hash below is the one 1.0.0 shipped.
    @Test
    fun theBaselineSchemaIsTheOneVersionOneShipped() {
        val json = File("schemas/com.cappielloantonio.tempo.database.AppDatabase/$baseline.json").readText()
        val hash = Regex(""""identityHash"\s*:\s*"([0-9a-f]+)"""").find(json)?.groupValues?.get(1)
        assertEquals(
            "AppDatabase's schema changed without a new version: raise it to ${baseline + 1} and add a " +
                "migration (did a field change on Child, Playlist or another entity?)",
            "1392810b5926a63b58dff74c651a2048",
            hash,
        )
    }

    @Test
    fun everyVersionAfterTheBaselineHasAMigration() {
        val current = exportedVersions().max()
        for (from in baseline until current) {
            assertTrue(
                "AppDatabase $from to ${from + 1} has no migration in AppDatabase.MIGRATIONS",
                AppDatabase.MIGRATIONS.any { it.startVersion == from && it.endVersion == from + 1 },
            )
        }
    }
}
