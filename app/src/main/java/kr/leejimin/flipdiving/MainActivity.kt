package kr.leejimin.flipdiving

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private var gameView: GameView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val view = GameView(this)
            gameView = view
            setContentView(view)
            // The decor view only exists after setContentView, so hide the bars afterwards.
            window.decorView.post { runCatching { hideSystemUi() } }
            showLastCrashIfAny()
        } catch (error: Throwable) {
            CrashLog.record(this, error)
            showError(error)
        }
    }

    private fun hideSystemUi() {
        runCatching {
            val decor = window.decorView
            if (!decor.isAttachedToWindow) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                decor.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    )
            }
        }
    }

    /** Shows the previous run's crash so a device-only failure is visible instead of a silent exit. */
    private fun showLastCrashIfAny() {
        val trace = CrashLog.last(this) ?: return
        runCatching {
            AlertDialog.Builder(this)
                .setTitle("이전 실행에서 오류가 있었어요")
                .setMessage(trace.take(3500))
                .setPositiveButton("닫기") { dialog, _ -> dialog.dismiss() }
                .setNeutralButton("기록 삭제") { _, _ -> CrashLog.clear(this) }
                .show()
        }
    }

    private fun showError(error: Throwable) {
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 96)
            setBackgroundColor(Color.parseColor("#0B2036"))
        }
        column.addView(TextView(this).apply {
            text = "Flip Diving을 시작하지 못했어요"
            setTextColor(Color.WHITE)
            textSize = 22f
        })
        column.addView(TextView(this).apply {
            text = error.stackTraceToString().take(4000)
            setTextColor(Color.parseColor("#B7CBDB"))
            textSize = 12f
            setPadding(0, 32, 0, 32)
        })
        column.addView(Button(this).apply {
            text = "다시 시도"
            setOnClickListener { recreate() }
        })
        column.addView(Button(this).apply {
            text = "오류 기록 삭제"
            setOnClickListener { CrashLog.clear(this@MainActivity); recreate() }
        })
        scroll.addView(column)
        setContentView(scroll)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        gameView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        gameView?.onPause()
    }

    override fun onDestroy() {
        gameView?.onDestroy()
        gameView = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val view = gameView
        if (view == null || !view.handleBack()) super.onBackPressed()
    }
}
