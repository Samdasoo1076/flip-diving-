package kr.leejimin.flipdiving

import android.content.Context
import android.os.Build

/**
 * Remembers the last uncaught crash so the next launch can show it instead of silently dying.
 * Written with commit() because the process is about to go away.
 */
object CrashLog {
    private const val PREFS = "flip_diving_crash"
    private const val LAST = "last"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val device = "기기: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(LAST, device + "\n\n" + error.stackTraceToString())
                    .commit()
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun last(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST, null)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(LAST).commit()
    }

    fun record(context: Context, error: Throwable) {
        runCatching {
            val device = "기기: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(LAST, device + "\n\n" + error.stackTraceToString())
                .commit()
        }
    }
}
