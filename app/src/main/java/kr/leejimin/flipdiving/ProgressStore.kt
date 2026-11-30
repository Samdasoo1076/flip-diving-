package kr.leejimin.flipdiving

import android.content.Context
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.ProgressCodec

/** Offline persistence: coins, best scores, unlocks, records, settings. */
class ProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("flip_diving", Context.MODE_PRIVATE)

    fun load(): Progress {
        val raw = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
        if (raw.isEmpty()) return Progress()
        return ProgressCodec.decode(raw)
    }

    fun save(progress: Progress) {
        val editor = prefs.edit()
        editor.clear()
        for ((key, value) in ProgressCodec.encode(progress)) {
            editor.putString(key, value)
        }
        editor.apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
