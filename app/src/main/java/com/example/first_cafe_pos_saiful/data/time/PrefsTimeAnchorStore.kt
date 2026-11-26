package com.example.first_cafe_pos_saiful.data.time

import android.content.Context
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.time.TimeAnchor
import com.example.cafepos.core.time.TimeAnchorStore

/** Persists a [TimeAnchor] as JSON in its own SharedPreferences file (commit() so it is on disk before we go on). */
class PrefsTimeAnchorStore(context: Context, fileName: String) : TimeAnchorStore {
    private val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)

    override fun load(): TimeAnchor? =
        prefs.getString(KEY, null)?.let { runCatching { PosJson.decodeFromString<TimeAnchor>(it) }.getOrNull() }

    override fun save(anchor: TimeAnchor) {
        prefs.edit().putString(KEY, PosJson.encodeToString(TimeAnchor.serializer(), anchor)).commit()
    }

    private companion object {
        const val KEY = "anchor"
    }
}
