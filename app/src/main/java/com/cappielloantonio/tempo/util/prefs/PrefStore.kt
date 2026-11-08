package com.cappielloantonio.tempo.util.prefs

import android.content.SharedPreferences
import com.cappielloantonio.tempo.App
import com.google.gson.Gson
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * The app's settings store and the property delegates the topic objects are written with
 * (code health ARCH-2): one place that reads with a default and writes with `apply()`, in place of
 * a getter/setter pair per setting.
 */
internal object PrefStore {
    // Read each time: tests replace the application, and with it the store
    val prefs: SharedPreferences get() = App.getInstance().preferences

    /** Passwords, encrypted (SecretStore). */
    val secrets: SharedPreferences get() = App.getInstance().secrets

    /** One Gson for the settings stored as JSON (a new one was made per write). */
    val gson = Gson()

    inline fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
    }

    // A stored number that doesn't parse (an older version's value, or one edited by hand) reads
    // as its default: a bare toInt() threw on every read of it, some of them at start-up
    fun number(key: String): String? =
        try {
            prefs.getString(key, null)?.trim()
        } catch (e: ClassCastException) {
            null
        }
}

internal fun stringPref(key: String, default: String) = object : ReadWriteProperty<Any?, String> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): String = PrefStore.prefs.getString(key, default) ?: default
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) = PrefStore.edit { putString(key, value) }
}

/** A string that may be unset; setting null removes it. */
internal fun nullableStringPref(key: String) = object : ReadWriteProperty<Any?, String?> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): String? = PrefStore.prefs.getString(key, null)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String?) =
        PrefStore.edit { if (value == null) remove(key) else putString(key, value) }
}

/** As [nullableStringPref], in the encrypted store. */
internal fun secretStringPref(key: String) = object : ReadWriteProperty<Any?, String?> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): String? = SecretStore.read(PrefStore.secrets, key)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String?) {
        PrefStore.secrets.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

internal fun booleanPref(key: String, default: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = PrefStore.prefs.getBoolean(key, default)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = PrefStore.edit { putBoolean(key, value) }
}

internal fun intPref(key: String, default: Int) = object : ReadWriteProperty<Any?, Int> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Int = PrefStore.prefs.getInt(key, default)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) = PrefStore.edit { putInt(key, value) }
}

internal fun longPref(key: String, default: Long) = object : ReadWriteProperty<Any?, Long> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Long = PrefStore.prefs.getLong(key, default)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) = PrefStore.edit { putLong(key, value) }
}

internal fun floatPref(key: String, default: Float) = object : ReadWriteProperty<Any?, Float> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Float = PrefStore.prefs.getFloat(key, default)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) = PrefStore.edit { putFloat(key, value) }
}

/**
 * A number stored as text, as a ListPreference or EditTextPreference keeps it; one that doesn't
 * parse reads as [default].
 */
internal fun <T : Number> numberPref(key: String, default: T, parse: (String) -> T?) = object : ReadWriteProperty<Any?, T> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): T = PrefStore.number(key)?.let(parse) ?: default
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) = PrefStore.edit { putString(key, value.toString()) }
}

internal fun intText(key: String, default: Int) = numberPref(key, default, String::toIntOrNull)

internal fun longText(key: String, default: Long) = numberPref(key, default, String::toLongOrNull)

internal fun doubleText(key: String, default: Double) = numberPref(key, default, String::toDoubleOrNull)

/** A time stamp ([System.currentTimeMillis]) and whether [waitMs] has passed since it. */
internal class Stamp(private val key: String, private val waitMs: Long) {
    fun mark() = PrefStore.edit { putLong(key, System.currentTimeMillis()) }

    fun hasPassed(): Boolean = PrefStore.prefs.getLong(key, 0) + waitMs < System.currentTimeMillis()

    fun clear(editor: SharedPreferences.Editor) {
        editor.remove(key)
    }
}
