package androidx.datastore.preferences.core

interface Preferences {
    class Key<T> internal constructor(val name: String)
}
fun booleanPreferencesKey(name: String): Preferences.Key<Boolean> = throw NotImplementedError()
fun stringPreferencesKey(name: String): Preferences.Key<String> = throw NotImplementedError()
fun intPreferencesKey(name: String): Preferences.Key<Int> = throw NotImplementedError()
fun longPreferencesKey(name: String): Preferences.Key<Long> = throw NotImplementedError()
fun floatPreferencesKey(name: String): Preferences.Key<Float> = throw NotImplementedError()
