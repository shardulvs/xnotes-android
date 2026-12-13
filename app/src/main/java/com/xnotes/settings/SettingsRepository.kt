package com.xnotes.settings

import android.content.Context
import com.xnotes.platform.JsonStore

class SettingsRepository(context: Context) {
    private val store = JsonStore.settings(context.applicationContext)

    fun load(): Settings = Settings.fromJson(store.read())

    fun save(settings: Settings) = store.write(settings.toJson())

    fun saveChecked(settings: Settings): Boolean = store.writeChecked(settings.toJson())
}

object LiveSettings {

    @Volatile private var value: Settings? = null

    fun get(repo: SettingsRepository): Settings = value ?: repo.load().also { value = it }

    fun set(settings: Settings) { value = settings }
}
