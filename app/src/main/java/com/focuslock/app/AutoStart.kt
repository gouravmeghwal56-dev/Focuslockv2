package com.focuslock.app

import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Tay time par session khud shuru. */
object Auto {
    private const val CH = "auto"
    private const val ID = 13
    const val WARN_MS = 5 * 60_000L
    private var lastCheck = 0L

    private fun p(c: Context) = c.getSharedPreferences("auto", Context.MODE_PRIVATE)

    fun isSet(c: Context) = p(c).contains("start")
    fun on(c: Context) = p(c).getBoolean("on", false)
    fun start(c: Context) = p(c).getInt("start", 18 * 60)
    fun dur(c: Context) = p(c).getInt("dur", 180)
    fun daily(c: Context) = p(c).getBoolean("daily", true)
    fun setDaily(c: Context, v: Boolean) { p(c).edit().putBoolean("daily", v).apply() }
    private fun handled(c: Context) = p(c).getLong("handled", 0L)

    /** ON karte waqt ka time yaad rakho, taaki beet chuka slot turant na chale. */
    fun setOn(c: Context, v: Boolean) {
        p(c).edit().putBoolean("on", v).putLong("armed", System.currentTimeMillis()).apply()
        if (!v) cancel(c)
    }

    fun save(c: Context, startMin: Int, durMin: Int) {
        p(c).edit().putInt("start", startMin).putInt("dur", durMin).putLong("handled", 0L).apply()
        setOn(c, true)
    }

    private fun at(c: Context, dayShift: Int): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, dayShift)
        cal.set(Calendar.HOUR_OF_DAY, start(c) / 60)
        cal.set(Calendar.MINUTE, start(c) % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** Agla start kab hai. */
    fun next(c: Context): Long {
        val today = at(c, 0)
        return if (today > System.currentTimeMillis() && today != handled(c)) today else at(c, 1)
    }

    fun skip(c: Context) {
        p(c).edit().putLong("handled", next(c)).apply()
        if (!daily(c)) setOn(c, false)
        cancel(c)
    }

    /** Time ho gaya ho to session shuru karo. Shuru kiya to true. */
    fun check(c: Context): Boolean {
        val up = SystemClock.uptimeMillis()
        if (up - lastCheck < 5_000L) return false
        lastCheck = up
        if (!on(c)) return false
        val now = System.currentTimeMillis()
        warn(c, now)
        var occ = at(c, 0)
        if (occ > now) occ = at(c, -1)
        val end = occ + dur(c) * 60_000L
        if (now >= end || occ == handled(c) || occ < p(c).getLong("armed", 0L)) return false
        p(c).edit().putLong("handled", occ).apply()
        if (!daily(c)) p(c).edit().putBoolean("on", false).apply()
        cancel(c)
        if (Store.sessionOn(c) || Store.selected(c).isEmpty()) return false
        Store.startSession(c, (end - now + 59_999L) / 60_000L)
        Notif.syncSession(c)
        return true
    }

    private fun warn(c: Context, now: Long) {
        val n = next(c)
        if (n - now > WARN_MS || p(c).getLong("warned", 0L) == n || Store.sessionOn(c)) return
        p(c).edit().putLong("warned", n).apply()
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(CH, "Auto start", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 4,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        m.notify(
            ID,
            Notification.Builder(c, CH)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("Focus session starts soon")
                .setContentText("Starts at ${clock12(start(c))}. Open FocusLock to skip.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter((n - now).coerceAtLeast(1000L))
                .build()
        )
    }

    private fun cancel(c: Context) {
        c.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}

/** Alarm, repeat ya "1x" wala icon. */
private class AutoIcon(ctx: Context, private val alarm: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var tint = C_TXT
    var once = false

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 2.3f / 24f
        c.translate(width / 2f - 12f * s, height / 2f - 12f * s)
        c.scale(s, s)
        paint.color = tint
        paint.strokeWidth = 2.2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.style = Paint.Style.STROKE
        fun line(a: Float, b: Float, x: Float, y: Float) = c.drawLine(a, b, x, y, paint)
        if (alarm) {
            c.drawCircle(12f, 13f, 7.5f, paint)
            line(12f, 9f, 12f, 13f)
            line(12f, 13f, 15f, 15f)
            line(3f, 6f, 6.5f, 3f)
            line(17.5f, 3f, 21f, 6f)
        } else if (once) {
            paint.style = Paint.Style.FILL
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 17f
            paint.textAlign = Paint.Align.CENTER
            c.drawText("1×", 12f, 18f, paint)
        } else {
            line(4f, 8f, 19f, 8f)
            line(15.5f, 4.5f, 19f, 8f)
            line(15.5f, 11.5f, 19f, 8f)
            line(5f, 16f, 20f, 16f)
            line(5f, 16f, 8.5f, 12.5f)
            line(5f, 16f, 8.5f, 19.5f)
        }
    }
}

/** Reset / Play / Stop ki jagah: [ON/OFF] [time] [Daily / Once]. */
class AutoBar(private val a: MainActivity) : LinearLayout(a) {
    private val status = TextView(a)
    private val power = AutoIcon(a, true)
    private val pill = TextView(a)
    private val repeat = AutoIcon(a, false)

    private val tick = object : Runnable {
        override fun run() {
            if (a.accEnabled()) Auto.check(a)
            refresh()
            postDelayed(this, 1000L)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        status.textSize = 13f
        status.gravity = Gravity.CENTER
        status.setPadding(a.dp(12), 0, a.dp(12), a.dp(8))
        status.setOnClickListener {
            if (soon()) {
                Auto.skip(a)
                a.toast("Skipped")
                refresh()
            }
        }
        addView(status, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(a)
        row.gravity = Gravity.CENTER
        fun lp(w: Int): LayoutParams {
            val l = LayoutParams(w, a.dp(56))
            l.setMargins(a.dp(10), 0, a.dp(10), 0)
            return l
        }
        pill.gravity = Gravity.CENTER
        pill.textSize = 18f
        pill.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        row.addView(power, lp(a.dp(56)))
        row.addView(pill, lp(a.dp(128)))
        row.addView(repeat, lp(a.dp(56)))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        power.setOnClickListener {
            if (locked()) return@setOnClickListener
            if (Auto.on(a)) Auto.setOn(a, false)
            else if (!Auto.isSet(a)) pickTime()
            else if (ready()) Auto.setOn(a, true)
            refresh()
        }
        pill.setOnClickListener { if (!locked() && ready()) pickTime() }
        repeat.setOnClickListener {
            if (!locked()) {
                Auto.setDaily(a, !Auto.daily(a))
                a.toast(if (Auto.daily(a)) "Repeats daily" else "Only once")
                refresh()
            }
        }
        refresh()
    }

    private fun locked(): Boolean {
        if (Store.sessionOn(a) && Store.strict(a)) {
            a.toast("Strict mode is ON, can't change right now")
            return true
        }
        return false
    }

    private fun ready(): Boolean {
        if (Store.selected(a).isEmpty()) {
            a.toast("Add apps in the Bags tab first")
            return false
        }
        if (!a.accEnabled()) {
            a.toast("Turn Accessibility ON first")
            return false
        }
        return true
    }

    private fun pickTime() {
        if (!ready()) return
        TimePickerDialog(a, { _, h, m -> pickDuration(h * 60 + m) }, Auto.start(a) / 60, Auto.start(a) % 60, false).show()
    }

    private fun pickDuration(startMin: Int) {
        val values = intArrayOf(15, 30, 45, 60, 90, 120, 180, 240)
        val names = Array(values.size) { Limits.fmtMin(values[it]) }
        AlertDialog.Builder(a)
            .setTitle("How long?")
            .setSingleChoiceItems(names, values.indexOf(Auto.dur(a))) { d, i ->
                Auto.save(a, startMin, values[i])
                d.dismiss()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun soon(): Boolean =
        Auto.on(a) && !Store.sessionOn(a) && Auto.next(a) - System.currentTimeMillis() <= Auto.WARN_MS

    private fun refresh() {
        val on = Auto.on(a)
        val left = (Auto.next(a) - System.currentTimeMillis()).coerceAtLeast(0L)
        val soon = soon()
        status.visibility = if (Store.sessionOn(a)) View.INVISIBLE else View.VISIBLE
        status.text = when {
            !on -> "Auto start is off"
            soon -> String.format("Starting in %d:%02d  ·  Skip", left / 60_000L, left / 1000L % 60L)
            else -> "Auto start in " + Limits.fmtMin(((left + 59_999L) / 60_000L).toInt())
        }
        status.setTextColor(if (soon) C_PRIMARY else a.C_DIMTXT)
        status.typeface = if (soon) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

        pill.text = if (Auto.isSet(a)) clock12(Auto.start(a)) else "Set time"
        pill.background = a.rounded(if (on) C_PRIMARY else C_TILE, 28)
        pill.setTextColor(if (on) Color.WHITE else a.C_DIMTXT)

        power.tint = if (on) C_PRIMARY else C_TXT
        power.background = a.rounded(C_TILE, 28)
        power.invalidate()
        repeat.once = !Auto.daily(a)
        repeat.tint = C_TXT
        repeat.background = a.rounded(C_TILE, 28)
        repeat.invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }
}
