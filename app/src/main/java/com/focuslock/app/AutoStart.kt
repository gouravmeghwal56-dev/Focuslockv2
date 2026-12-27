package com.focuslock.app

import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** Tay time par session khud shuru. */
object Auto {
    private const val CH = "auto2"
    private const val SKIP = "com.focuslock.app.SKIP_AUTO"
    private var listening = false
    private val skipRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            skip(c)
            Toast.makeText(c, "Auto start skipped", Toast.LENGTH_SHORT).show()
        }
    }
    private const val ID = 13
    const val WARN_MS = 5 * 60_000L
    private var lastCheck = 0L

    private fun p(c: Context) = c.getSharedPreferences("auto", Context.MODE_PRIVATE)

    fun isSet(c: Context) = p(c).contains("start")
    fun on(c: Context) = p(c).getBoolean("on", false)
    fun start(c: Context) = p(c).getInt("start", 18 * 60)
    fun dur(c: Context) = p(c).getInt("dur", 180)
    fun daily(c: Context) = p(c).getBoolean("daily", false)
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

    /** Daily wale pichhle 3 time (start to duration). */
    fun presets(c: Context): List<Pair<Int, Int>> =
        (p(c).getString("presets", "") ?: "").split(",").mapNotNull {
            val x = it.split(":")
            if (x.size == 2) Pair(x[0].toInt(), x[1].toInt()) else null
        }

    private fun storePresets(c: Context, l: List<Pair<Int, Int>>) {
        p(c).edit().putString("presets", l.joinToString(",") { "${it.first}:${it.second}" }).apply()
    }

    fun addPreset(c: Context, startMin: Int, durMin: Int) {
        storePresets(c, (listOf(Pair(startMin, durMin)) + presets(c).filter { it.first != startMin }).take(3))
    }

    fun removePreset(c: Context, startMin: Int) {
        storePresets(c, presets(c).filter { it.first != startMin })
    }

    /** Aaj ka time nikal chuka? */
    fun passed(c: Context) = at(c, 0) <= System.currentTimeMillis()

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
        m.createNotificationChannel(NotificationChannel(CH, "Auto start", NotificationManager.IMPORTANCE_HIGH))
        val app = c.applicationContext
        if (!listening) {
            listening = true
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(skipRx, IntentFilter(SKIP), Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(skipRx, IntentFilter(SKIP))
            }
        }
        val skipIntent = PendingIntent.getBroadcast(
            app, 5, Intent(SKIP).setPackage(app.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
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
                .setContentText("Starts at ${clock12(start(c))}. Expand to skip.")
                .addAction(Notification.Action.Builder(null, "Skip", skipIntent).build())
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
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
            val box = RectF(4.5f, 4.5f, 19.5f, 19.5f)
            c.drawArc(box, 200f, 140f, false, paint)
            c.drawArc(box, 20f, 140f, false, paint)
            line(19f, 9.5f, 19.5f, 5.5f)
            line(19f, 9.5f, 15f, 9f)
            line(5f, 14.5f, 4.5f, 18.5f)
            line(5f, 14.5f, 9f, 15f)
        }
    }
}

/** Reset / Play / Stop ki jagah: [ON/OFF] [time] [Daily / Once]. */
class AutoBar(private val a: MainActivity) : LinearLayout(a) {
    private val status = TextView(a)
    private val power = AutoIcon(a, true)
    private val pill = TextView(a)
    private val repeat = AutoIcon(a, false)
    private val powerCap = TextView(a)
    private val pillCap = TextView(a)
    private val repeatCap = TextView(a)

    private val tick = object : Runnable {
        override fun run() {
            if (a.accEnabled()) Auto.check(a)
            AutoBackup.maybe(a)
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
        fun column(cap: TextView, button: View, w: Int) {
            val col = LinearLayout(a)
            col.orientation = VERTICAL
            col.gravity = Gravity.CENTER_HORIZONTAL
            cap.textSize = 11f
            cap.gravity = Gravity.CENTER
            cap.setPadding(0, 0, 0, a.dp(4))
            col.addView(cap, LayoutParams(w, LayoutParams.WRAP_CONTENT))
            col.addView(button, LayoutParams(w, a.dp(56)))
            val l = LayoutParams(w, LayoutParams.WRAP_CONTENT)
            l.setMargins(a.dp(10), 0, a.dp(10), 0)
            row.addView(col, l)
        }
        pill.gravity = Gravity.CENTER
        pill.textSize = 18f
        pill.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        column(powerCap, power, a.dp(56))
        column(pillCap, pill, a.dp(128))
        column(repeatCap, repeat, a.dp(56))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        power.setOnClickListener {
            if (locked()) return@setOnClickListener
            if (Auto.on(a)) Auto.setOn(a, false)
            else if (!Auto.isSet(a)) editSheet()
            else if (!Auto.daily(a) && Auto.passed(a)) editSheet()
            else if (ready()) Auto.setOn(a, true)
            refresh()
        }
        pill.setOnClickListener { if (!locked()) editSheet() }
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

    private fun txt(t: String, size: Float, color: Int, bold: Boolean): TextView {
        val v = TextView(a)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        v.gravity = Gravity.CENTER
        if (bold) v.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        return v
    }

    private fun wheel(names: Array<String>): NumberPicker {
        val p = NumberPicker(a)
        p.minValue = 0
        p.maxValue = names.size - 1
        p.displayedValues = names
        p.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (Build.VERSION.SDK_INT >= 29) {
            p.textColor = C_TXT
            p.textSize = a.dp(24).toFloat()
        }
        return p
    }

    private fun chip(t: String, onTap: () -> Unit): TextView {
        val v = txt(t, 15f, C_TXT, true)
        v.setPadding(0, a.dp(11), 0, a.dp(11))
        v.setOnClickListener { onTap() }
        pressEffect(v)
        return v
    }

    private fun paintChip(v: TextView, sel: Boolean) {
        v.background = a.rounded(if (sel) C_PRIMARY else C_TILE, 18)
        v.setTextColor(if (sel) Color.WHITE else C_TXT)
    }

    private fun line(views: List<View>): LinearLayout {
        val r = LinearLayout(a)
        r.gravity = Gravity.CENTER_VERTICAL
        for (v in views) {
            val l = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            l.setMargins(a.dp(3), 0, a.dp(3), 0)
            r.addView(v, l)
        }
        return r
    }

    /** Time, duration aur Daily / Once: sab ek popup mein, app ke theme mein. */
    private fun editSheet() {
        if (!ready()) return
        var start = Auto.start(a)
        var dur = Auto.dur(a)
        var daily = Auto.daily(a)

        // Once naya set kar rahe ho to abhi se 5 min aage se shuru
        if (!daily && !Auto.on(a)) start = (Schedule.nowMin() + 5) % 1440

        val hint = txt("", 13f, a.C_DIMTXT, false)
        val durations = intArrayOf(15, 30, 45, 60, 120, 180)
        val chips = ArrayList<TextView>()
        lateinit var dailyChip: TextView
        lateinit var onceChip: TextView
        lateinit var quick: View
        val saved = LinearLayout(a)
        var fillSaved: () -> Unit = {}

        // alarm jaise wheel: ghanta, minute, AM/PM
        val hour = wheel(Array(12) { "${it + 1}" })
        val minute = wheel(Array(60) { String.format("%02d", it) })
        val half = wheel(arrayOf("AM", "PM"))
        half.wrapSelectorWheel = false

        fun show() {
            val h12 = (start / 60) % 12
            hour.value = if (h12 == 0) 11 else h12 - 1
            minute.value = start % 60
            half.value = start / 720
            val wait = (start - Schedule.nowMin() + 1440) % 1440
            val end = clock12((start + dur) % 1440)
            hint.text = "Starts in " + Limits.fmtMin(if (wait == 0) 1440 else wait) + "  ·  ends " + end
            for (i in chips.indices) paintChip(chips[i], durations[i] == dur)
            quick.visibility = if (daily) View.GONE else View.VISIBLE
            fillSaved()
            saved.visibility = if (daily && saved.childCount > 0) View.VISIBLE else View.GONE
            paintChip(dailyChip, daily)
            paintChip(onceChip, !daily)
        }
        for (w in listOf(hour, minute, half)) {
            w.setOnValueChangedListener { _, _, _ ->
                start = half.value * 720 + ((hour.value + 1) % 12) * 60 + minute.value
                show()
            }
        }

        val root = LinearLayout(a)
        root.orientation = VERTICAL
        root.background = a.rounded(C_CARD, 28)
        root.setPadding(a.dp(20), a.dp(18), a.dp(20), a.dp(18))
        fun add(v: View, top: Int) {
            val l = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            l.topMargin = a.dp(top)
            root.addView(v, l)
        }

        onceChip = chip("Once") { daily = false; show() }
        dailyChip = chip("Daily") { daily = true; show() }
        add(line(listOf(onceChip, dailyChip)), 0)

        quick = line(listOf(1, 5, 10, 30).map { n ->
            chip("in ${n}m") {
                start = (Schedule.nowMin() + n) % 1440
                show()
            }.also { paintChip(it, false) }
        })
        add(quick, 8)

        fillSaved = {
            saved.removeAllViews()
            for ((s, d) in Auto.presets(a)) {
                val c = chip(clock12(s) + "\n" + Limits.fmtMin(d)) {
                    start = s
                    dur = d
                    show()
                }
                c.textSize = 13f
                paintChip(c, s == start && d == dur)
                c.setOnLongClickListener {
                    Auto.removePreset(a, s)
                    a.toast("Removed")
                    show()
                    true
                }
                val l = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                l.setMargins(a.dp(3), 0, a.dp(3), 0)
                saved.addView(c, l)
            }
        }
        add(saved, 8)

        val wheels = LinearLayout(a)
        wheels.gravity = Gravity.CENTER
        for (w in listOf(hour, minute, half)) {
            val l = LayoutParams(a.dp(76), a.dp(140))
            l.setMargins(a.dp(6), 0, a.dp(6), 0)
            wheels.addView(w, l)
        }
        add(wheels, 10)
        add(hint, 4)

        for (d in durations) {
            chips.add(chip(Limits.fmtMin(d)) {
                dur = d
                show()
            })
        }
        add(line(chips), 14)

        val scroll = ScrollView(a)
        scroll.addView(root)
        val dlg = AlertDialog.Builder(a).setView(scroll).create()

        val cancel = chip("Cancel") { dlg.dismiss() }
        cancel.background = a.rounded(C_LINE, 20)
        val save = chip("Save") {
            Auto.setDaily(a, daily)
            Auto.save(a, start, dur)
            if (daily) Auto.addPreset(a, start, dur)
            dlg.dismiss()
            refresh()
        }
        save.background = a.rounded(C_PRIMARY, 20)
        save.setTextColor(Color.WHITE)
        add(line(listOf(cancel, save)), 14)

        show()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        dlg.window?.setLayout(minOf(a.dp(360), a.resources.displayMetrics.widthPixels), LayoutParams.WRAP_CONTENT)
    }

    private fun soon(): Boolean =
        Auto.on(a) && !Store.sessionOn(a) && Auto.next(a) - System.currentTimeMillis() <= Auto.WARN_MS

    private fun refresh() {
        val on = Auto.on(a)
        val left = (Auto.next(a) - System.currentTimeMillis()).coerceAtLeast(0L)
        val soon = soon()
        status.visibility = if (Store.sessionOn(a)) View.INVISIBLE else View.VISIBLE
        // aakhri 5 min mein upar wala "Ends at" chhupao, warna wo auto time ka lagta hai
        val box = parent as? LinearLayout
        if (box != null) box.getChildAt(box.indexOfChild(this) - 1)?.alpha = if (soon) 0f else 1f
        powerCap.text = if (on) "ON" else "OFF"
        pillCap.text = if (Auto.isSet(a)) "for " + Limits.fmtMin(Auto.dur(a)) else "start time"
        repeatCap.text = if (Auto.daily(a)) "Daily" else "Once"
        powerCap.setTextColor(if (on) C_PRIMARY else a.C_DIMTXT)
        pillCap.setTextColor(a.C_DIMTXT)
        repeatCap.setTextColor(a.C_DIMTXT)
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
