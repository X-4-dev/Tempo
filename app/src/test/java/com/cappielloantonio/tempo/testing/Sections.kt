package com.cappielloantonio.tempo.testing

import androidx.lifecycle.Observer
import com.cappielloantonio.tempo.util.Section

/** Pages observe a view model's sections, and a section takes its requests' answers only while observed. */
object Sections {
    /** Observes every [Section] the view model holds, as its page would; returns the view model. */
    @JvmStatic
    fun <T : Any> observed(viewModel: T): T {
        var type: Class<*>? = viewModel.javaClass
        while (type != null) {
            for (field in type.declaredFields) {
                if (!Section::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                (field.get(viewModel) as Section<Any?>).observeForever(Observer { })
            }
            type = type.superclass
        }
        return viewModel
    }
}
