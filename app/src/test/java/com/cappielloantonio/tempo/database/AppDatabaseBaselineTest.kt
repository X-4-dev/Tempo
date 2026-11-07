package com.cappielloantonio.tempo.database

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
