package com.cappielloantonio.tempo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The design rules from archive/handoff/ui-review (tier 2), checked over the resource files themselves so
 * a new layout can't quietly break them: a type scale of four sizes and three weights whose colours
 * follow the theme, and spacing on the 4dp grid.
 */
class DesignSystemTest {
    private val res: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun layouts(): List<File> = res.listFiles { f -> f.isDirectory && f.name.startsWith("layout") }!!
        .flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".xml") }!!.toList() }

    private val typography get() = File(res, "values/typography.xml").readText()

    /** name -> body of each <style> in typography.xml */
    private fun textStyles(): Map<String, String> = Regex("""<style name="([A-Za-z.]+)"[^>]*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL)
        .findAll(typography).associate { it.groupValues[1] to it.groupValues[2] }

    private val sizes = setOf(12, 14, 18, 24)

    // ---- Type ----------------------------------------------------------------------------------

    @Test
    fun theTextStylesUseFourSizes() {
        val used = Regex("""textSize">(\d+)sp<""").findAll(typography).map { it.groupValues[1].toInt() }.toSet()

        assertTrue("sizes $used", sizes.containsAll(used))
    }

    @Test
    fun theTextStylesUseThreeWeights() {
        val weights = textStyles().values.map { body ->
            val family = Regex("""fontFamily">([^<]+)<""").find(body)?.groupValues?.get(1)
            when {
                "textStyle\">bold" in body -> "bold"
                family == "sans-serif-medium" -> "medium"
                family == null || family == "sans-serif" -> "regular"
                else -> family
            }
        }.toSet()

        assertTrue("weights $weights", setOf("regular", "medium", "bold").containsAll(weights))
    }

    // The owner chose the phone's own font (Roboto): nothing bundled, a smaller APK
    @Test
    fun textUsesTheSystemFontAndNoneIsBundled() {
        val bundled = File(res, "font").listFiles()?.map { it.name }.orEmpty()
        val references = (layouts() + File(res, "values/typography.xml"))
            .filter { "@font/" in it.readText() }
            .map { "${it.parentFile.name}/${it.name}" }

        assertEquals("bundled fonts", emptyList<String>(), bundled)
        assertEquals("references to bundled fonts", emptyList<String>(), references)
    }

    @Test
    fun textColoursComeFromTheTheme() {
        val fixed = textStyles().filter { (_, body) -> Regex("""textColor">@color/""").containsMatchIn(body) }.keys

        assertEquals("styles with a fixed colour (dynamic colour can't reach them)", emptySet<String>(), fixed)
    }

    @Test
    fun layoutsUseTheScaleForTheirOwnTextSizes() {
        // The fast-scroll bubble shows one big letter over the list; it isn't running text
        val allowed = mapOf("layout_fast_scrollbar.xml" to 48)
        val off = layouts().flatMap { file ->
            Regex("""textSize="(\d+)sp"""").findAll(file.readText()).map { it.groupValues[1].toInt() }
                .filter { it !in sizes && allowed[file.name] != it }
                .map { "${file.parentFile.name}/${file.name}: ${it}sp" }
                .toList()
        }

        assertEquals(emptyList<String>(), off)
    }

    // ---- Spacing -------------------------------------------------------------------------------

    @Test
    fun spacingIsOnTheFourDpGrid() {
        // Hairlines and elevations (1-2dp) are below the grid on purpose
        val spacing = Regex("""(?:layout_margin\w*|padding\w*|drawablePadding|iconPadding|cornerRadius)="(\d+)dp"""")
        val off = layouts().flatMap { file ->
            spacing.findAll(file.readText()).map { it.value }
                .filter { val v = Regex("""(\d+)dp""").find(it)!!.groupValues[1].toInt(); v > 2 && v % 4 != 0 }
                .map { "${file.parentFile.name}/${file.name}: $it" }
                .toList()
        }

        assertEquals(emptyList<String>(), off)
    }

    @Test
    fun sizesAreOnTheFourDpGrid() {
        // 18dp is Material's small icon size; 1-2dp are lines
        val size = Regex("""layout_(?:width|height)="(\d+)dp"""")
        val off = layouts().flatMap { file ->
            size.findAll(file.readText()).map { it.groupValues[1].toInt() to it.value }
                .filter { (v, _) -> v > 2 && v % 4 != 0 && v != 18 }
                .map { (_, attr) -> "${file.parentFile.name}/${file.name}: $attr" }
                .toList()
        }

        assertEquals(emptyList<String>(), off)
    }
}
