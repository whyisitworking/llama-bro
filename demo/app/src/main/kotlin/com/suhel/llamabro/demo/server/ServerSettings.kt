package com.suhel.llamabro.demo.server

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Server mode's stored values, in the app's settings [store] beside the rest (docs/design/server.md §3). */
class ServerSettings(private val store: DataStore<Preferences>) {
    /** The server's key, the person's own (D249); null until they type one. */
    val key: Flow<String?> = store.data.map { it[KEY] }

    suspend fun setKey(key: String) {
        store.edit { it[KEY] = key }
    }

    private companion object {
        val KEY = stringPreferencesKey("server_key")
    }
}
