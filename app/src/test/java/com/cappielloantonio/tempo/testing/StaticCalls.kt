package com.cappielloantonio.tempo.testing

import java.lang.reflect.Modifier

/**
 * Calls a Kotlin object's `@JvmStatic` method through its static entry point, as Java callers do.
 * Kotlin calls go through the object's instance, which a static mock doesn't see, so a Kotlin test
 * verifies a static mock of an object with this: `mock.verify { callStatic(X::class.java, "f", eq(1)) }`.
 */
fun callStatic(type: Class<*>, name: String, vararg args: Any?): Any? =
    type.methods.single { it.name == name && Modifier.isStatic(it.modifiers) }.invoke(null, *args)
