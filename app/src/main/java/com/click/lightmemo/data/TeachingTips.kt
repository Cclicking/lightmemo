package com.click.lightmemo.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class TeachingTip(val key: String) {
    REPEAT_RECORD("repeat_record"),
    ADD_PRESET("add_preset"),
    REPLACE_RECOGNIZED_FOOD("replace_recognized_food"),
}

internal class TeachingTips(context: Context, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("teaching_tips", Context.MODE_PRIVATE)
    private val _completed = MutableStateFlow(emptyMap<TeachingTip, Boolean>())
    val completed = _completed.asStateFlow()

    init {
        scope.launch {
            val saved = TeachingTip.entries.associateWith { preferences.getBoolean(it.key, false) }
            // A click during the first read takes precedence over the saved value.
            _completed.update { saved + it }
        }
    }

    fun complete(tip: TeachingTip) {
        if (_completed.value[tip] == true) return
        _completed.update { it + (tip to true) }
        scope.launch { preferences.edit().putBoolean(tip.key, true).apply() }
    }
}
