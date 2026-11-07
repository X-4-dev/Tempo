package com.cappielloantonio.tempo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * BUILD-3 (v1 review): allowBackup="false" turns off cloud backup only. From Android 12 a
 * device-to-device transfer still copies the app's data, the plain-text password in the shared
 * preferences among it, unless dataExtractionRules exclude it. Nothing of the app's goes along,
 * either way. Read from the sources (Gradle runs unit tests from app/).
 */
class BackupRulesTest {
    private val domains = listOf("root", "file", "database", "sharedpref", "external")

    private fun parse(path: String): Element {
        val file = File(path)
        assertTrue("${file.absolutePath} missing", file.exists())
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(file).documentElement
    }

    @Test
    fun theManifestPointsAtTheDataExtractionRules() {
        val application = parse("src/main/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        val android = "http://schemas.android.com/apk/res/android"

        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertEquals("false", application.getAttributeNS(android, "allowBackup"))
    }

    @Test
    fun neitherABackupNorADeviceTransferTakesAnything() {
        val rules = parse("src/main/res/xml/data_extraction_rules.xml")

        for (section in listOf("cloud-backup", "device-transfer")) {
            val element = rules.getElementsByTagName(section).item(0) as Element?
                ?: throw AssertionError("no <$section>")
            val excludes = element.getElementsByTagName("exclude")
            val excluded = (0 until excludes.length).map { excludes.item(it) as Element }
                .filter { it.getAttribute("path") == "." }
                .map { it.getAttribute("domain") }
            assertEquals("<$section> excludes every domain", domains.toSet(), excluded.toSet())
            assertEquals("<$section> includes nothing", 0, element.getElementsByTagName("include").length)
        }
    }
}
