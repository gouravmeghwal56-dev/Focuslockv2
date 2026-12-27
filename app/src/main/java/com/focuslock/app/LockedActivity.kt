package com.focuslock.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Study First / Sleep Lock ki chhoti "Locked" screen. */
class LockedActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private val dim = Runnable { setBright(0.02f) }

    private fun setBright(v: Float) {
        val lp = window.attributes
        lp.screenBrightness = v   // -1 = phone ki apni brightness
        window.attributes = lp
    }

    /** Sleep screen: pehle normal brightness, 3 second baad dim. Touch karne par phir se. */
    private fun wake() {
        ui.removeCallbacks(dim)
        setBright(-1f)
        if (intent?.getBooleanExtra("sleep", false) == true) ui.postDelayed(dim, 3000L)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) wake()
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        wake()
    }

    override fun onPause() {
        ui.removeCallbacks(dim)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this)
        build()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        build()
    }

    // Back dabane par locked app par wapas nahi, seedha Home
    override fun onBackPressed() {
        goHome()
    }

    private fun goHome() {
        val h = Intent(Intent.ACTION_MAIN)
        h.addCategory(Intent.CATEGORY_HOME)
        h.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(h)
        } catch (e: Exception) {
        }
        finish()
    }

    private fun startSession() {
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
        finish()
    }

    private fun build() {
        val msg = intent?.getStringExtra("msg") ?: "Locked"
        val sleep = intent?.getBooleanExtra("sleep", false) ?: false
        val dens = resources.displayMetrics.density
        fun d(v: Int) = (v * dens).toInt()

        // Sleep Lock: kaali screen, halke rang (brightness wake() sambhalta hai)
        val bg = if (sleep) Color.BLACK else C_BG
        wake()
        window.setBackgroundDrawable(ColorDrawable(bg))
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (sleep) window.decorView.systemUiVisibility = 0

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.setBackgroundColor(bg)
        root.setPadding(d(32), d(32), d(32), d(32))

        val icon = if (sleep) ScheduleIconView.MOON else ScheduleIconView.LOCK
        val iconTint = if (sleep) Color.parseColor("#7A3F1C") else C_ORANGE
        val iconView: View = ScheduleIconView(this, icon, iconTint)
        root.addView(iconView, LinearLayout.LayoutParams(d(76), d(76)))

        val title = TextView(this)
        title.text = if (sleep) "Sleep Lock" else "Study First"
        title.textSize = 30f
        title.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        title.setTextColor(if (sleep) Color.parseColor("#8A8583") else C_TXT)
        title.gravity = Gravity.CENTER
        val tl = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        tl.topMargin = d(18)
        root.addView(title, tl)

        val sub = TextView(this)
        sub.text = if (sleep) "Opens at " + clock12(Schedule.sleepEnd(this)) else msg
        sub.textSize = 18f
        sub.setTextColor(Color.parseColor(if (sleep) "#55514F" else "#A9A2A0"))
        sub.gravity = Gravity.CENTER
        val sl = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sl.topMargin = d(8)
        root.addView(sub, sl)

        fun button(label: String, fill: Int, fg: Int, onClick: () -> Unit) {
            val b = TextView(this)
            b.text = label
            b.textSize = 17f
            b.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            b.setTextColor(fg)
            b.gravity = Gravity.CENTER
            val g = GradientDrawable()
            g.setColor(fill)
            g.cornerRadius = d(26).toFloat()
            b.background = g
            b.setOnClickListener { onClick() }
            val bp = LinearLayout.LayoutParams(d(280), d(54))
            bp.topMargin = d(14)
            root.addView(b, bp)
        }
        if (!sleep) {
            button("Start focus session", C_ORANGE, Color.WHITE) { startSession() }
            button("Go home", C_TILE, C_TXT) { goHome() }
        } else {
            button("Go home", Color.parseColor("#161514"), Color.parseColor("#8A8583")) { goHome() }
        }

        setContentView(root)
    }
}
