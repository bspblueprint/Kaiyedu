package com.bspblueprint.kaiyedu.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The person's choices on the Settings tab. They stay on the phone. */
class AppSettings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var _checkUpdates by mutableStateOf(store.getBoolean("checkUpdates", true))
    var checkUpdates: Boolean
        get() = _checkUpdates
        set(value) { _checkUpdates = value; store.edit().putBoolean("checkUpdates", value).apply() }

    private var _speed by mutableFloatStateOf(store.getFloat("speed", 1f))
    var speed: Float
        get() = _speed
        set(value) { _speed = value; store.edit().putFloat("speed", value).apply() }

    private var _translateTo by mutableStateOf(store.getString("translateTo", "ta") ?: "ta")
    var translateTo: String
        get() = _translateTo
        set(value) { _translateTo = value; store.edit().putString("translateTo", value).apply() }
}
