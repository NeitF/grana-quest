package com.granaquest.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File

/** Guarda tudo num arquivo JSON privado do app. Nada sai do celular. */
class Repository private constructor(context: Context) {
    private val file = File(context.filesDir, "grana.json")
    private val _data = MutableStateFlow(load())
    val data: StateFlow<AppData> = _data

    @Synchronized
    fun update(f: (AppData) -> AppData) {
        val next = f(_data.value)
        if (next == _data.value) return
        _data.value = next
        save(next)
    }

    private fun load(): AppData {
        val loaded = runCatching { if (file.exists()) json.decodeFromString<AppData>(file.readText()) else null }.getOrNull()
        val d = loaded ?: AppData()
        return if (d.settings.startedAt == 0L) d.copy(settings = d.settings.copy(startedAt = System.currentTimeMillis())) else d
    }

    private fun save(d: AppData) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(AppData.serializer(), d))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun exportJson(): String = json.encodeToString(AppData.serializer(), _data.value)

    fun importJson(text: String): Boolean {
        val d = runCatching { json.decodeFromString<AppData>(text) }.getOrNull() ?: return false
        update { d }
        return true
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        @Volatile private var instance: Repository? = null

        fun get(context: Context): Repository =
            instance ?: synchronized(this) { instance ?: Repository(context.applicationContext).also { instance = it } }
    }
}
