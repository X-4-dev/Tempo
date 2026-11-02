package com.cappielloantonio.tempo.search

import com.google.gson.annotations.SerializedName
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * The recent list is kept as JSON in the preferences, and R8 renames fields and enum constants in
 * release builds (seen as "a", "b", "c", "e"): a list written by one build then reads as damaged in
 * the next and is replaced (emulator pass, EP-2). Every stored name must be fixed in the source.
 */
class RecentItemsStoredNamesTest {
    @Test
    fun everyStoredFieldNamesItselfInTheJson() {
        val fields = RecentItem::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
        assertEquals(5, fields.size)
        for (field in fields) {
            assertEquals(field.name, field.getAnnotation(SerializedName::class.java)?.value)
        }
    }

    @Test
    fun everyKindNamesItselfInTheJson() {
        for (constant in RecentItem.Kind.values()) {
            val field = RecentItem.Kind::class.java.getField(constant.name)
            assertEquals(constant.name, field.getAnnotation(SerializedName::class.java)?.value)
        }
    }

    @Test
    fun aListWrittenByAnEarlierBuildReadsBack() {
        val json = """[{"kind":"ALBUM","id":"al-1","title":"Kind of Blue","subtitle":"Miles Davis","coverArt":"c-1"},""" +
            """{"kind":"QUERY","id":"tango","title":"tango"}]"""
        val items = RecentItems({ json }, {}).all()
        assertEquals(
            listOf(
                RecentItem(RecentItem.Kind.ALBUM, "al-1", "Kind of Blue", "Miles Davis", "c-1"),
                RecentItem.query("tango"),
            ),
            items,
        )
    }
}
