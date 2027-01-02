package com.s17labs.koda.session

/** Minimal key-value store so session persistence can be unit-tested without Android. */
interface PrefsStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
    fun remove(vararg keys: String)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

class MemoryPrefsStore : PrefsStore {
    private val values = mutableMapOf<String, Any?>()

    override fun getString(key: String): String? = values[key] as? String

    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun remove(vararg keys: String) {
        keys.forEach { values.remove(it) }
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        values[key] as? Boolean ?: default

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }
}
