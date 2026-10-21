package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.model.GeneratorRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the generator builder may save, asks before leaving, and regenerates (spec §10.4). */
class GeneratorBuilderStateTest {
    private val tango = Card(SmartFields.byKey("genre")!!, Match.IS_ANY_OF, CardValue.Texts(listOf("Tango")))
    private val form = RulesForm(listOf(tango), Order.RANDOM, 200, Refresh.DEFAULT)
    private val row = GeneratorRow(id = 7, name = "Tango", rules = GeneratorRules.write(form), refresh = "START")

    private fun editing() = GeneratorBuilderState(row, RulesReader.readGenerator(row.rules), GeneratorRefresh.of(row.refresh))

    @Test
    fun aGeneratorNeedsAConditionToSave() {
        val state = GeneratorBuilderState(null, RulesForm.NEW, GeneratorRefresh.START)
        state.name = "Empty"
        assertFalse(state.canSave())

        state.form = form
        assertTrue(state.canSave())

        state.name = "  "
        assertFalse("a blank name", state.canSave())
    }

    @Test
    fun anIncompleteCardCantBeSaved() {
        val state = GeneratorBuilderState(null, RulesForm(listOf(tango.copy(value = CardValue.Texts(listOf(" ")))), Order.RANDOM, 200, Refresh.DEFAULT), GeneratorRefresh.START)
        state.name = "Tango"

        assertFalse(state.canSave())
    }

    @Test
    fun onlyNameOrRefreshChangedIsNotARulesChange() {
        val state = editing()
        assertFalse(state.isDirty())

        state.name = "Tango nights"
        state.refresh = GeneratorRefresh.WEEKLY
        assertTrue(state.isDirty())
        assertFalse(state.rulesChanged())

        state.form = form.copy(order = Order.TITLE)
        assertTrue(state.rulesChanged())
    }

    @Test
    fun aRefreshChangeAloneMakesItDirty() {
        val state = editing()

        state.refresh = GeneratorRefresh.ASK

        assertTrue(state.isDirty())
        assertTrue(state.canSave())
    }
}
