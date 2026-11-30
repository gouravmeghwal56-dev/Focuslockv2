package com.focuslock.app

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Schedule tab ka data aur rules: Study First aur Sleep Lock. */
object Schedule {
    private fun p(c: Context) = c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    // ---------- Study First: roz pehle study apps X minute, phir baaki apps ----------
    fun studyOn(c: Context) = p(c).getBoolean("sch_study_on", false)
    fun setStudyOn(c: Context, v: Boolean) { p(c).edit().putBoolean("sch_study_on", v).apply() }
    fun studyMin(c: Context) = p(c).getInt("sch_study_min", 30)
    fun setStudyMin(c: Context, v: Int) { p(c).edit().putInt("sch_study_min", v).apply() }
    fun studyApps(c: Context): Set<String> = HashSet(p(c).getStringSet("sch_study_apps", emptySet()) ?: emptySet())
    fun setStudyApps(c: Context, v: Set<String>) { p(c).edit().putStringSet("sch_study_apps", HashSet(v)).apply() }

    // ---------- Sleep Lock ----------
    fun sleepOn(c: Context) = p(c).getBoolean("sch_sleep_on", false)
    fun setSleepOn(c: Context, v: Boolean) { p(c).edit().putBoolean("sch_sleep_on", v).apply() }
    fun sleepStart(c: Context) = p(c).getInt("sch_sleep_start", 22 * 60)
    fun setSleepStart(c: Context, v: Int) { p(c).edit().putInt("sch_sleep_start", v).apply() }
    fun sleepEnd(c: Context) = p(c).getInt("sch_sleep_end", 6 * 60)
    fun setSleepEnd(c: Context, v: Int) { p(c).edit().putInt("sch_sleep_end", v).apply() }
    fun sleepApps(c: Context): Set<String> = HashSet(p(c).getStringSet("sch_sleep_apps", emptySet()) ?: emptySet())
    fun setSleepApps(c: Context, v: Set<String>) { p(c).edit().putStringSet("sch_sleep_apps", HashSet(v)).apply() }

    fun anyOn(c: Context) = studyOn(c) || sleepOn(c)

    fun sleepingNow(c: Context): Boolean {
        if (!sleepOn(c)) return false
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val s = sleepStart(c)
        val e = sleepEnd(c)
        if (s == e) return false
        return if (s < e) now >= s && now < e else now >= s || now < e
    }

    private fun installed(c: Context, pkg: String): Boolean =
        try { c.packageManager.getApplicationInfo(pkg, 0); true } catch (e: Exception) { false }

    /** Aaj study apps par kitne minute hue (sab study apps mila kar). */
    fun studiedMin(c: Context): Int {
        var total = 0L
        for (v in Limits.usedToday(c, studyApps(c)).values) total += v
        return (total / 60_000L).toInt()
    }

    /** Study First abhi baaki apps rok raha hai? Setup adhoora ho to kuch block nahi hota. */
    fun studyPending(c: Context): Boolean {
        if (!studyOn(c) || !Limits.hasAccess(c)) return false
        if (studyApps(c).none { installed(c, it) }) return false
        return studiedMin(c) < studyMin(c)
    }

    /** Is app ko abhi band karna hai to message, warna null. */
    fun blockMessage(c: Context, pkg: String): String? {
        if (pkg == "com.android.settings") return null
        if (sleepingNow(c) && pkg in sleepApps(c)) return "Sleep Lock is ON"
        // Focus session ke dauran Bag ke rules chalte hain, Study First nahi
        if (Store.sessionOn(c) || pkg in studyApps(c) || pkg in Store.soundApps(c)) return null
        // Sirf wahi apps jo app drawer mein dikhte hain (system popups ko nahi chhedna)
        if (!studyOn(c) || c.packageManager.getLaunchIntentForPackage(pkg) == null) return null
        if (!studyPending(c)) return null
        val left = studyMin(c) - studiedMin(c)
        return "Study first: ${Limits.fmtMin(left)} left"
    }
}

/** Chhote icons: calendar, sunrise, moon (24x24 grid). */
class ScheduleIconView(ctx: Context, private val kind: Int, private val tint: Int) : View(ctx) {
    companion object {
        const val CALENDAR = 0
        const val SUN = 1
        const val MOON = 2
        const val GIFT = 3
        const val LOCK = 4
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height) / 24f
        if (s <= 0f) return
        canvas.save()
        canvas.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        canvas.scale(s, s)
        paint.color = tint
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.style = Paint.Style.STROKE
        when (kind) {
            CALENDAR -> {
                rect.set(3.5f, 5f, 20.5f, 21f)
                canvas.drawRoundRect(rect, 3f, 3f, paint)
                canvas.drawLine(3.5f, 10f, 20.5f, 10f, paint)
                canvas.drawLine(8f, 3f, 8f, 7f, paint)
                canvas.drawLine(16f, 3f, 16f, 7f, paint)
            }
            SUN -> {
                paint.style = Paint.Style.FILL
                rect.set(6.5f, 11f, 17.5f, 22f)
                canvas.drawArc(rect, 180f, 180f, true, paint)
                paint.style = Paint.Style.STROKE
                canvas.drawLine(3f, 20f, 21f, 20f, paint)
                canvas.drawLine(12f, 4f, 12f, 7f, paint)
                canvas.drawLine(4.5f, 8.5f, 6.8f, 10.5f, paint)
                canvas.drawLine(19.5f, 8.5f, 17.2f, 10.5f, paint)
            }
            GIFT -> {
                rect.set(3.5f, 8f, 20.5f, 12f)
                canvas.drawRoundRect(rect, 1.5f, 1.5f, paint)
                rect.set(5f, 12f, 19f, 21f)
                canvas.drawRoundRect(rect, 2f, 2f, paint)
                canvas.drawLine(12f, 8f, 12f, 21f, paint)
                rect.set(7f, 3f, 12f, 8f)
                canvas.drawOval(rect, paint)
                rect.set(12f, 3f, 17f, 8f)
                canvas.drawOval(rect, paint)
            }
            LOCK -> {
                rect.set(5f, 10.5f, 19f, 21f)
                canvas.drawRoundRect(rect, 3f, 3f, paint)
                rect.set(8f, 3f, 16f, 12f)
                canvas.drawArc(rect, 180f, 180f, false, paint)
                canvas.drawLine(8f, 7.5f, 8f, 10.5f, paint)
                canvas.drawLine(16f, 7.5f, 16f, 10.5f, paint)
                canvas.drawLine(12f, 14.5f, 12f, 17f, paint)
            }
            else -> {
                val full = Path()
                full.addCircle(11f, 12.5f, 9f, Path.Direction.CW)
                val cut = Path()
                cut.addCircle(16.5f, 8.5f, 7.5f, Path.Direction.CW)
                full.op(cut, Path.Op.DIFFERENCE)
                paint.style = Paint.Style.FILL
                canvas.drawPath(full, paint)
            }
        }
        canvas.restore()
    }
}

/** ON / OFF switch. */
class SwitchView(ctx: Context, private val on: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = if (on) C_ORANGE else C_LINE
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(if (on) w - h / 2f else h / 2f, h / 2f, h * 0.38f, paint)
    }
}

/**
 * Left panel ka animated illustration + do line ka quote (Detox page wale font mein).
 * Drawing 200 x 170 grid par hoti hai. Sirf screen par dikhne ke waqt animate hota hai.
 */
abstract class QuoteArtView(ctx: Context, private val line1: String, private val line2: String) : View(ctx) {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val rect = RectF()

    protected fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        rect.set(l, t, r, b)
        c.drawRoundRect(rect, rad, rad, paint)
    }

    /** Illustration ke neeche halki parchhai. */
    protected fun shadow(c: Canvas, halfW: Float) {
        paint.style = Paint.Style.FILL
        paint.color = 0x14000000
        rect.set(100f - halfW, 163f, 100f + halfW, 172f)
        c.drawOval(rect, paint)
    }

    protected abstract fun drawArt(c: Canvas, now: Long)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val dens = resources.displayMetrics.density
        paint.typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        var size = minOf(w * 0.11f, dens * 32.4f)
        paint.textSize = size
        val widest = maxOf(paint.measureText(line1), paint.measureText(line2))
        if (widest > w * 0.92f) size *= (w * 0.92f) / widest
        val textH = size * 3.2f

        val s = minOf(w / 200f, (height - textH) / 175f) * 0.86f
        if (s <= 0f) return
        val top = (height - 175f * s - textH) / 2f
        canvas.save()
        canvas.translate((w - 200f * s) / 2f, top)
        canvas.scale(s, s)
        drawArt(canvas, SystemClock.uptimeMillis())
        canvas.restore()

        paint.style = Paint.Style.FILL
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        val y = top + 175f * s + size * 1.5f
        paint.color = Color.rgb(17, 17, 17)
        canvas.drawText(line1, w / 2f, y, paint)
        paint.color = C_ORANGE
        canvas.drawText(line2, w / 2f, y + size * 1.15f, paint)

        if (isShown) postInvalidateDelayed(33L)
    }
}

/** Calendar halka tairta hai, aur har din par bari-bari tick lagta hai. */
class ScheduleArtView(ctx: Context) : QuoteArtView(ctx, "Shape Your Day,", "Your Way.") {
    override fun drawArt(c: Canvas, now: Long) {
        val wave = Math.sin(now % 3200L / 3200.0 * 2.0 * Math.PI).toFloat()
        shadow(c, 60f + wave * 5f)
        c.save()
        c.translate(0f, wave * 3.5f)

        box(c, 32f, 36f, 168f, 156f, 18f, Color.WHITE)
        box(c, 32f, 36f, 168f, 72f, 18f, C_ORANGE)
        box(c, 32f, 58f, 168f, 72f, 0f, C_ORANGE)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = C_DARK
        rect.set(32f, 36f, 168f, 156f)
        c.drawRoundRect(rect, 18f, 18f, paint)
        box(c, 60f, 22f, 72f, 52f, 6f, C_DARK)
        box(c, 128f, 22f, 140f, 52f, 6f, C_DARK)

        // 12 din, har din 1.1 sec: pehle box uchhalta hai, phir tick banta hai
        val step = 1100L
        val cur = ((now / step) % 12L).toInt()
        val t = (now % step) / step.toFloat()
        for (i in 0..11) {
            val x = 48f + (i % 4) * 28f
            val y = 82f + (i / 4) * 22f
            if (i == cur) continue
            val done = i < cur
            box(c, x, y, x + 20f, y + 16f, 4f, if (done) (C_ORANGE and 0x00FFFFFF) or 0x55000000 else C_TILE)
        }
        val x = 48f + (cur % 4) * 28f
        val y = 82f + (cur / 4) * 22f
        val pop = if (t < 0.3f) Math.sin(t / 0.3f * Math.PI).toFloat() * 3f else 0f
        box(c, x - pop, y - pop, x + 20f + pop, y + 16f + pop, 4f, C_ORANGE)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.WHITE
        val a = ((t - 0.15f) / 0.2f).coerceIn(0f, 1f)
        val b = ((t - 0.35f) / 0.25f).coerceIn(0f, 1f)
        if (a > 0f) c.drawLine(x + 5f, y + 8f, x + 5f + 4f * a, y + 8f + 4f * a, paint)
        if (b > 0f) c.drawLine(x + 9f, y + 12f, x + 9f + 7f * b, y + 12f - 8f * b, paint)
        c.restore()
    }
}

/** Page ke cards ek ke baad ek neeche se aate hain. */
fun staggerIn(group: ViewGroup) {
    val d = group.resources.displayMetrics.density
    for (i in 0 until group.childCount) {
        val v = group.getChildAt(i)
        v.alpha = 0f
        v.translationY = d * 28f
        v.animate().alpha(1f).translationY(0f).setStartDelay(i * 60L).setDuration(320L)
            .setInterpolator(DecelerateInterpolator(1.8f)).start()
    }
}

/** Card dabane par halka sa dabta hai. */
fun pressEffect(v: View) {
    v.setOnTouchListener { view, ev ->
        when (ev.action) {
            MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setStartDelay(0L).setDuration(90L).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                view.animate().scaleX(1f).scaleY(1f).setStartDelay(0L).setDuration(140L).start()
        }
        false
    }
}

/** Schedule sub-tab: sirf do cards. */
object ScheduleUi {
    private fun locked(a: MainActivity): Boolean {
        if (Store.sessionOn(a) && Store.strict(a)) {
            a.toast("Strict mode is ON, can't change right now")
            return true
        }
        return false
    }

    private fun clock(min: Int) = String.format("%02d:%02d", min / 60, min % 60)

    private fun text(a: MainActivity, t: String, size: Float, color: Int, bold: Boolean): TextView {
        val v = TextView(a)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        return v
    }

    private fun card(a: MainActivity, icon: Int, title: String, sub: String, end: View, onClick: () -> Unit): View {
        val c = LinearLayout(a)
        c.orientation = LinearLayout.HORIZONTAL
        c.gravity = Gravity.CENTER_VERTICAL
        c.background = a.rounded(C_CARD, 24)
        c.setPadding(a.dp(16), a.dp(18), a.dp(18), a.dp(18))

        val iv = ScheduleIconView(a, icon, C_ORANGE)
        iv.setPadding(0, 0, 0, 0)
        val holder = LinearLayout(a)
        holder.gravity = Gravity.CENTER
        holder.background = a.rounded((C_ORANGE and 0x00FFFFFF) or 0x1F000000, 16)
        holder.addView(iv, LinearLayout.LayoutParams(a.dp(30), a.dp(30)))
        c.addView(holder, LinearLayout.LayoutParams(a.dp(54), a.dp(54)))

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(a.dp(16), 0, a.dp(10), 0)
        col.addView(text(a, title, 18f, C_TXT, true))
        col.addView(text(a, sub, 13f, a.C_DIMTXT, false))
        c.addView(col, LinearLayout.LayoutParams(0, a.WRAP, 1f))
        c.addView(end)
        c.setOnClickListener { onClick() }
        pressEffect(c)
        return c
    }

    fun content(a: MainActivity): View {
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL

        val on = Schedule.studyOn(a)
        val studySub = if (!on) {
            "Open study apps before other apps"
        } else if (!Limits.hasAccess(a)) {
            "Usage access needed, tap to fix"
        } else if (Schedule.studyPending(a)) {
            "${Limits.fmtMin(Schedule.studiedMin(a))} / ${Limits.fmtMin(Schedule.studyMin(a))} studied today"
        } else {
            "Done for today, all apps open"
        }
        val sw = SwitchView(a, on)
        sw.layoutParams = LinearLayout.LayoutParams(a.dp(54), a.dp(30))
        sw.setOnClickListener {
            if (!locked(a)) {
                if (Schedule.studyOn(a)) {
                    Schedule.setStudyOn(a, false)
                    a.onLimitsTabChanged()
                } else {
                    turnStudyOn(a)
                }
            }
        }
        col.addView(card(a, ScheduleIconView.SUN, "Study First", studySub, sw) {
            if (!locked(a)) studyDialog(a)
        })

        val sleepSub = if (Schedule.sleepOn(a)) {
            "On · ${clock(Schedule.sleepStart(a))} to ${clock(Schedule.sleepEnd(a))}"
        } else {
            "Block selected apps during sleep time"
        }
        val arrow = text(a, "›", 28f, C_DARK, false)
        val lp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        lp.topMargin = a.dp(12)
        col.addView(card(a, ScheduleIconView.MOON, "Sleep Lock", sleepSub, arrow) {
            if (!locked(a)) sleepDialog(a)
        }, lp)
        staggerIn(col)
        return col
    }

    /** ON karne se pehle: study apps chune hon aur Usage access + Accessibility ON ho. */
    private fun turnStudyOn(a: MainActivity) {
        if (Schedule.studyApps(a).isEmpty()) {
            pickApps(a, "Study apps", Schedule.studyApps(a)) {
                Schedule.setStudyApps(a, it)
                if (it.isNotEmpty()) turnStudyOn(a)
            }
            return
        }
        if (!Limits.hasAccess(a)) {
            a.toast("Allow Usage access for FocusLock, then turn this on")
            try {
                a.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (e: Exception) {
            }
            return
        }
        if (!a.accEnabled()) {
            a.toast("Turn Accessibility ON first")
            return
        }
        Schedule.setStudyOn(a, true)
        a.onLimitsTabChanged()
    }

    private fun studyDialog(a: MainActivity) {
        val items = arrayOf(
            "Study apps (${Schedule.studyApps(a).size})",
            "Study time: ${Limits.fmtMin(Schedule.studyMin(a))}",
            if (Schedule.studyOn(a)) "Turn off" else "Turn on"
        )
        AlertDialog.Builder(a)
            .setTitle("Study First")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> pickApps(a, "Study apps", Schedule.studyApps(a)) {
                        Schedule.setStudyApps(a, it)
                        a.onLimitsTabChanged()
                    }
                    1 -> minutesDialog(a)
                    else -> if (Schedule.studyOn(a)) {
                        Schedule.setStudyOn(a, false)
                        a.onLimitsTabChanged()
                    } else {
                        turnStudyOn(a)
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun minutesDialog(a: MainActivity) {
        val values = intArrayOf(15, 30, 45, 60, 90, 120)
        val names = Array(values.size) { Limits.fmtMin(values[it]) }
        AlertDialog.Builder(a)
            .setTitle("Study time before other apps")
            .setSingleChoiceItems(names, values.indexOf(Schedule.studyMin(a))) { d, i ->
                Schedule.setStudyMin(a, values[i])
                d.dismiss()
                a.onLimitsTabChanged()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun sleepDialog(a: MainActivity) {
        val items = arrayOf(
            "Sleep time: ${clock(Schedule.sleepStart(a))}",
            "Wake up time: ${clock(Schedule.sleepEnd(a))}",
            "Blocked apps (${Schedule.sleepApps(a).size})"
        )
        val on = Schedule.sleepOn(a)
        AlertDialog.Builder(a)
            .setTitle("Sleep Lock: " + if (on) "ON" else "OFF")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> pickTime(a, Schedule.sleepStart(a)) { Schedule.setSleepStart(a, it) }
                    1 -> pickTime(a, Schedule.sleepEnd(a)) { Schedule.setSleepEnd(a, it) }
                    else -> pickApps(a, "Blocked at night", Schedule.sleepApps(a)) {
                        Schedule.setSleepApps(a, it)
                        a.onLimitsTabChanged()
                        sleepDialog(a)
                    }
                }
            }
            .setPositiveButton(if (on) "Turn off" else "Turn on") { _, _ ->
                if (!on && Schedule.sleepApps(a).isEmpty()) {
                    a.toast("Choose apps to block first")
                    sleepDialog(a)
                } else if (!on && !a.accEnabled()) {
                    a.toast("Turn Accessibility ON first")
                } else {
                    Schedule.setSleepOn(a, !on)
                    a.onLimitsTabChanged()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun pickTime(a: MainActivity, cur: Int, save: (Int) -> Unit) {
        TimePickerDialog(a, { _, h, m ->
            save(h * 60 + m)
            a.onLimitsTabChanged()
            sleepDialog(a)
        }, cur / 60, cur % 60, true).show()
    }

    /** Ek saath kai apps chunne wali list (chune hue upar). */
    private fun pickApps(a: MainActivity, title: String, have: Set<String>, save: (Set<String>) -> Unit) {
        val pm = a.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(i, 0)
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.second != a.packageName && it.second != "com.android.settings" }
            .distinctBy { it.second }
            .sortedWith(compareBy<Pair<String, String>>({ it.second !in have }, { it.first.lowercase() }))
        val names = Array(apps.size) { apps[it].first }
        val checked = BooleanArray(apps.size) { apps[it].second in have }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setMultiChoiceItems(names, checked) { _, k, v -> checked[k] = v }
            .setPositiveButton("Save") { _, _ ->
                save(apps.indices.filter { checked[it] }.map { apps[it].second }.toSet())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
