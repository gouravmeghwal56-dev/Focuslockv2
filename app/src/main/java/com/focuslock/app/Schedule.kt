package com.focuslock.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.SystemClock
import android.provider.AlarmClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** 0..1439 minute ko "10:30 PM" jaisa. */
fun clock12(min: Int): String {
    val h = (min / 60) % 12
    return String.format("%d:%02d %s", if (h == 0) 12 else h, min % 60, if (min < 720) "AM" else "PM")
}

/** Schedule tab ka data aur rules: Study First aur Sleep Lock. */
object Schedule {
    private fun p(c: Context) = c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    // ---------- Study First: chune hue (locked) apps tab tak band jab tak ek poora session na ho ----------
    fun studyOn(c: Context) = p(c).getBoolean("sch_study_on", false)
    fun setStudyOn(c: Context, v: Boolean) { p(c).edit().putBoolean("sch_study_on", v).apply() }

    /** Kitne minute ka session poora karna hai (default 1 ghanta). */
    fun studyMin(c: Context) = p(c).getInt("sch_unlock_min", 60)
    fun setStudyMin(c: Context, v: Int) { p(c).edit().putInt("sch_unlock_min", v).apply() }

    /** Locked apps (YouTube, Instagram ...). */
    fun studyApps(c: Context): Set<String> = HashSet(p(c).getStringSet("sch_lock_apps", emptySet()) ?: emptySet())
    fun setStudyApps(c: Context, v: Set<String>) { p(c).edit().putStringSet("sch_lock_apps", HashSet(v)).apply() }

    // ---------- Sleep Lock: sone se uthne tak sab band, sirf allowed apps + phone + camera chalenge ----------
    fun sleepOn(c: Context) = p(c).getBoolean("sch_sleep_on", false)
    fun setSleepOn(c: Context, v: Boolean) { p(c).edit().putBoolean("sch_sleep_on", v).apply() }
    fun sleepStart(c: Context) = p(c).getInt("sch_sleep_start", 22 * 60)
    fun setSleepStart(c: Context, v: Int) { p(c).edit().putInt("sch_sleep_start", v).apply() }
    fun sleepEnd(c: Context) = p(c).getInt("sch_sleep_end", 6 * 60)
    fun setSleepEnd(c: Context, v: Int) { p(c).edit().putInt("sch_sleep_end", v).apply() }

    /** Sleep time par chalne wale (allowed) apps. Pehli baar: Clock/Alarm aur Messages. */
    fun sleepApps(c: Context): Set<String> {
        val saved = p(c).getStringSet("sch_sleep_allow", null)
        return if (saved != null) HashSet(saved) else defaultSleepAllow(c)
    }
    fun setSleepApps(c: Context, v: Set<String>) { p(c).edit().putStringSet("sch_sleep_allow", HashSet(v)).apply() }

    private fun defaultSleepAllow(c: Context): Set<String> {
        val out = HashSet<String>()
        val intents = listOf(
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
        )
        for (i in intents) {
            try {
                for (r in c.packageManager.queryIntentActivities(i, 0)) out.add(r.activityInfo.packageName)
            } catch (e: Exception) {
            }
        }
        return out
    }

    fun anyOn(c: Context) = studyOn(c) || sleepOn(c)

    fun nowMin(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /** Abhi ka time s se e ke beech hai? (raat paar karne wala bhi) */
    fun inWindow(s: Int, e: Int): Boolean {
        val now = nowMin()
        if (s == e) return false
        return if (s < e) now >= s && now < e else now >= s || now < e
    }

    fun sleepingNow(c: Context): Boolean = sleepOn(c) && inWindow(sleepStart(c), sleepEnd(c))

    private fun installed(c: Context, pkg: String): Boolean =
        try { c.packageManager.getApplicationInfo(pkg, 0); true } catch (e: Exception) { false }

    private fun dayKey(ms: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ms
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Agar abhi ka (ya abhi poora hua) session kaafi lamba tha aur timer poora ho gaya,
     * to aaj ke liye Study First unlock. Beech me chhodne par kuch nahi.
     */
    fun settle(c: Context) {
        val until = Store.until(c)
        if (until <= 0L) return
        if (System.currentTimeMillis() < until) return
        if (Store.sessionMinutes(c) >= studyMin(c)) {
            p(c).edit().putInt("sch_done_day", dayKey(until)).apply()
        }
    }

    fun studyDoneToday(c: Context): Boolean {
        settle(c)
        return p(c).getInt("sch_done_day", 0) == dayKey(System.currentTimeMillis())
    }

    /** Chalte hue session ke kitne minute ho chuke (progress dikhane ke liye). */
    fun studiedMin(c: Context): Int {
        if (!Store.sessionOn(c)) return 0
        val total = Store.sessionMinutes(c) * 60_000L
        val left = (Store.until(c) - System.currentTimeMillis()).coerceAtLeast(0L)
        return ((total - left) / 60_000L).toInt().coerceIn(0, studyMin(c))
    }

    /** Study First abhi locked apps rok raha hai? Setup adhoora ho to kuch block nahi hota. */
    fun studyPending(c: Context): Boolean {
        if (!studyOn(c)) return false
        if (studyApps(c).none { installed(c, it) }) return false
        return !studyDoneToday(c)
    }

    /** Is app ko abhi band karna hai to message, warna null. */
    fun blockMessage(c: Context, pkg: String): String? {
        if (pkg == "com.android.settings") return null
        // Focus session chal raha ho to Bag ke rules chalte hain, session beech me nahi kategi
        if (Store.sessionOn(c)) return null
        // Sirf wahi apps jo app drawer mein dikhte hain (system popups ko nahi chhedna)
        if (c.packageManager.getLaunchIntentForPackage(pkg) == null) return null
        if (sleepingNow(c) && pkg !in sleepApps(c)) return "Sleep Lock is ON"
        if (studyOn(c) && pkg in studyApps(c) && studyPending(c)) {
            return "Finish a ${Limits.fmtMin(studyMin(c))} session to unlock"
        }
        return null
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
    private var cur: AlertDialog? = null

    private fun locked(a: MainActivity): Boolean {
        if (Store.sessionOn(a) && Store.strict(a)) {
            a.toast("Strict mode is ON, can't change right now")
            return true
        }
        return false
    }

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
        val need = Limits.fmtMin(Schedule.studyMin(a))
        val studySub = if (!on) {
            "Locked apps open after one $need session"
        } else if (Schedule.studyDoneToday(a)) {
            "Done for today, apps unlocked"
        } else if (Store.sessionOn(a)) {
            if (Store.sessionMinutes(a) >= Schedule.studyMin(a)) {
                "${Limits.fmtMin(Schedule.studiedMin(a))} / $need done"
            } else {
                "This session is shorter than $need"
            }
        } else {
            "Finish a $need session to unlock"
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
            val from = Schedule.sleepStart(a)
            val to = Schedule.sleepEnd(a)
            if (Schedule.sleepingNow(a)) {
                "On until ${clock12(to)}"
            } else {
                "Starts in ${Limits.fmtMin((from - Schedule.nowMin() + 1440) % 1440)} · ${clock12(from)} to ${clock12(to)}"
            }
        } else {
            "Lock everything while you sleep"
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

    // ---------- Popup ke chhote parts ----------

    /** Chhota rounded box: upar label, neeche badi value. Dabane par onClick. */
    private fun row(a: MainActivity, label: String, value: String, size: Float, icon: Int? = null, onClick: () -> Unit): View {
        val r = LinearLayout(a)
        r.orientation = LinearLayout.VERTICAL
        r.background = a.rounded((C_ORANGE and 0x00FFFFFF) or 0x1F000000, 18)
        r.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        if (icon != null) {
            val lp = LinearLayout.LayoutParams(a.dp(18), a.dp(18))
            lp.rightMargin = a.dp(6)
            top.addView(ScheduleIconView(a, icon, C_ORANGE), lp)
        }
        top.addView(text(a, label, 12f, a.C_DIMTXT, false))
        r.addView(top)
        r.addView(text(a, value, size, C_TXT, true))
        r.setOnClickListener { onClick() }
        pressEffect(r)
        return r
    }

    private fun button(a: MainActivity, label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
        val b = text(a, label, 16f, fg, true)
        b.gravity = Gravity.CENTER
        b.background = a.rounded(bg, 20)
        b.setPadding(0, a.dp(14), 0, a.dp(14))
        b.setOnClickListener { onClick() }
        pressEffect(b)
        return b
    }

    /** Dono popups ka common dhancha: title + ON/OFF tag, beech me rows, neeche Close aur action button. */
    private fun sheet(a: MainActivity, title: String, on: Boolean, body: List<View>, action: String, onAction: () -> Unit) {
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.background = a.rounded(C_CARD, 28)
        root.setPadding(a.dp(22), a.dp(22), a.dp(22), a.dp(20))
        root.minimumWidth = a.dp(340)

        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(text(a, title, 22f, C_TXT, true), LinearLayout.LayoutParams(0, a.WRAP, 1f))
        val tag = text(a, if (on) "ON" else "OFF", 13f, if (on) Color.WHITE else a.C_DIMTXT, true)
        tag.setPadding(a.dp(12), a.dp(5), a.dp(12), a.dp(5))
        tag.background = a.rounded(if (on) C_ORANGE else C_LINE, 14)
        head.addView(tag)
        root.addView(head)

        for (v in body) {
            val lp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
            lp.topMargin = a.dp(12)
            root.addView(v, lp)
        }

        val btns = LinearLayout(a)
        btns.orientation = LinearLayout.HORIZONTAL
        val l = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        l.rightMargin = a.dp(6)
        val r = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        r.leftMargin = a.dp(6)
        btns.addView(button(a, "Close", C_LINE, C_TXT) { cur?.dismiss() }, l)
        btns.addView(button(a, action, C_ORANGE, Color.WHITE) {
            cur?.dismiss()
            onAction()
        }, r)
        val blp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        blp.topMargin = a.dp(18)
        root.addView(btns, blp)

        val dlg = AlertDialog.Builder(a).setView(root).create()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        cur = dlg
        dlg.show()
    }

    /** "YouTube, Instagram +2" jaisa chhota summary. */
    private fun appNames(a: MainActivity, set: Set<String>): String {
        val pm = a.packageManager
        val names = set.mapNotNull {
            try { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() } catch (e: Exception) { null }
        }.sorted()
        if (names.isEmpty()) return "None"
        return if (names.size <= 3) names.joinToString(", ") else names.take(3).joinToString(", ") + " +" + (names.size - 3)
    }

    /** "Allowed apps" box: naam ki jagah app icons, zyada hon to "+N". */
    private fun iconRow(a: MainActivity, label: String, set: Set<String>, onClick: () -> Unit): View {
        val pm = a.packageManager
        val apps = set.mapNotNull {
            try {
                val info = pm.getApplicationInfo(it, 0)
                Pair(pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info))
            } catch (e: Exception) {
                null
            }
        }.sortedBy { it.first.lowercase() }

        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.background = a.rounded((C_ORANGE and 0x00FFFFFF) or 0x1F000000, 18)
        box.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        box.addView(text(a, label, 12f, a.C_DIMTXT, false))
        val line = LinearLayout(a)
        line.gravity = Gravity.CENTER_VERTICAL
        for (app in apps.take(6)) {
            val iv = android.widget.ImageView(a)
            iv.setImageDrawable(app.second)
            iv.contentDescription = app.first
            val lp = LinearLayout.LayoutParams(a.dp(30), a.dp(30))
            lp.rightMargin = a.dp(6)
            line.addView(iv, lp)
        }
        if (apps.size > 6) line.addView(text(a, "+${apps.size - 6}", 15f, C_TXT, true))
        if (apps.isEmpty()) line.addView(text(a, "None", 17f, C_TXT, true))
        val lp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        lp.topMargin = a.dp(6)
        box.addView(line, lp)
        box.setOnClickListener { onClick() }
        pressEffect(box)
        return box
    }

    // ---------- Study First ----------

    /** ON karne se pehle: locked apps chune hon aur Accessibility ON ho. */
    private fun turnStudyOn(a: MainActivity) {
        if (Schedule.studyApps(a).isEmpty()) {
            pickApps(a, "Apps to lock", Schedule.studyApps(a), { }) {
                Schedule.setStudyApps(a, it)
                if (it.isNotEmpty()) turnStudyOn(a)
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
        val on = Schedule.studyOn(a)
        val body = listOf(
            row(a, "Locked apps", appNames(a, Schedule.studyApps(a)), 18f) {
                cur?.dismiss()
                pickApps(a, "Apps to lock", Schedule.studyApps(a), { studyDialog(a) }) {
                    Schedule.setStudyApps(a, it)
                    a.onLimitsTabChanged()
                    studyDialog(a)
                }
            },
            row(a, "Unlock after", Limits.fmtMin(Schedule.studyMin(a)) + " session", 20f) {
                cur?.dismiss()
                minutesDialog(a)
            },
            text(a, "These apps stay locked until you finish one full focus session. Quitting midway does not count.", 13f, a.C_DIMTXT, false)
        )
        sheet(a, "Study First", on, body, if (on) "Turn off" else "Turn on") {
            if (on) {
                Schedule.setStudyOn(a, false)
                a.onLimitsTabChanged()
            } else {
                turnStudyOn(a)
            }
        }
    }

    private fun minutesDialog(a: MainActivity) {
        val values = intArrayOf(30, 45, 60, 90, 120)
        val names = Array(values.size) { Limits.fmtMin(values[it]) }
        AlertDialog.Builder(a)
            .setTitle("Session needed to unlock")
            .setSingleChoiceItems(names, values.indexOf(Schedule.studyMin(a))) { d, i ->
                Schedule.setStudyMin(a, values[i])
                d.dismiss()
                a.onLimitsTabChanged()
                studyDialog(a)
            }
            .setNegativeButton("Cancel") { _, _ -> studyDialog(a) }
            .show()
    }

    // ---------- Sleep Lock ----------

    /** Ek hi popup: ring se dono time, saath mein allowed apps aur On / Off. Save dabane par hi badalta hai. */
    private fun sleepDialog(a: MainActivity, from: Int = Schedule.sleepStart(a), to: Int = Schedule.sleepEnd(a)) {
        val on = Schedule.sleepOn(a)
        var s = from
        var e = to
        val land = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

        val sTime = text(a, "", 22f, C_TXT, true)
        val eTime = text(a, "", 22f, C_TXT, true)
        val main = text(a, "", 16f, Color.WHITE, true)
        lateinit var ring: SleepRingView

        fun refresh() {
            sTime.text = clock12(s)
            eTime.text = clock12(e)
            val now = Schedule.inWindow(s, e)
            main.text = when {
                on && now -> "Save · locks now"
                on -> "Save"
                now -> "Lock now"
                else -> "Turn on"
            }
        }
        ring = SleepRingView(a, s, e) { ns, ne ->
            s = ns
            e = ne
            refresh()
        }

        // Sleep / Wake up box: neeche -5 aur +5 se exact time
        fun timeBox(label: String, icon: Int, value: TextView, step: (Int) -> Unit): View {
            val box = LinearLayout(a)
            box.orientation = LinearLayout.VERTICAL
            box.gravity = Gravity.CENTER_HORIZONTAL
            box.background = a.rounded((C_ORANGE and 0x00FFFFFF) or 0x1F000000, 18)
            box.setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10))
            val head = LinearLayout(a)
            head.gravity = Gravity.CENTER
            val ip = LinearLayout.LayoutParams(a.dp(16), a.dp(16))
            ip.rightMargin = a.dp(6)
            head.addView(ScheduleIconView(a, icon, C_ORANGE), ip)
            head.addView(text(a, label, 12f, a.C_DIMTXT, false))
            box.addView(head)
            box.addView(value)
            val steps = LinearLayout(a)
            for ((name, d) in listOf("−5" to -5, "+5" to 5)) {
                val chip = button(a, name, C_CARD, C_TXT) { step(d) }
                chip.textSize = 13f
                chip.setPadding(0, a.dp(6), 0, a.dp(6))
                val lp = LinearLayout.LayoutParams(a.dp(52), a.WRAP)
                lp.setMargins(a.dp(3), a.dp(6), a.dp(3), 0)
                steps.addView(chip, lp)
            }
            box.addView(steps)
            return box
        }
        fun move(ns: Int, ne: Int) {
            if (ns == ne) return
            s = ns
            e = ne
            ring.set(s, e)
            refresh()
        }
        val pair = LinearLayout(a)
        val l = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        l.rightMargin = a.dp(5)
        val r = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        r.leftMargin = a.dp(5)
        pair.addView(timeBox("Sleep", ScheduleIconView.MOON, sTime) { move((s + it + 1440) % 1440, e) }, l)
        pair.addView(timeBox("Wake up", ScheduleIconView.SUN, eTime) { move(s, (e + it + 1440) % 1440) }, r)

        fun save() {
            Schedule.setSleepStart(a, s)
            Schedule.setSleepEnd(a, e)
        }
        val apps = iconRow(a, "Allowed apps", Schedule.sleepApps(a)) {
            cur?.dismiss()
            pickApps(a, "Allowed at night", Schedule.sleepApps(a), { sleepDialog(a, s, e) }) {
                Schedule.setSleepApps(a, it)
                a.onLimitsTabChanged()
                sleepDialog(a, s, e)
            }
        }

        main.gravity = Gravity.CENTER
        main.background = a.rounded(C_ORANGE, 20)
        main.setPadding(0, a.dp(14), 0, a.dp(14))
        main.setOnClickListener {
            cur?.dismiss()
            save()
            if (!on) {
                if (!a.accEnabled()) {
                    a.toast("Turn Accessibility ON first")
                } else {
                    Schedule.setSleepOn(a, true)
                    // reminder notification ke liye permission
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        a.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 41)
                    }
                }
            }
            a.onLimitsTabChanged()
        }
        pressEffect(main)
        val other = button(a, if (on) "Turn off" else "Save", C_LINE, C_TXT) {
            cur?.dismiss()
            if (on) Schedule.setSleepOn(a, false) else save()
            a.onLimitsTabChanged()
        }
        val btns = LinearLayout(a)
        val bl = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        bl.rightMargin = a.dp(5)
        val br = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        br.leftMargin = a.dp(5)
        btns.addView(other, bl)
        btns.addView(main, br)

        val head = LinearLayout(a)
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(text(a, "Sleep Lock", 22f, C_TXT, true), LinearLayout.LayoutParams(0, a.WRAP, 1f))
        val tag = text(a, if (on) "ON" else "OFF", 13f, if (on) Color.WHITE else a.C_DIMTXT, true)
        tag.setPadding(a.dp(12), a.dp(5), a.dp(12), a.dp(5))
        tag.background = a.rounded(if (on) C_ORANGE else C_LINE, 14)
        head.addView(tag)

        val side = LinearLayout(a)
        side.orientation = LinearLayout.VERTICAL
        fun add(v: View, top: Int) {
            val lp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
            lp.topMargin = a.dp(top)
            side.addView(v, lp)
        }
        add(pair, 12)
        add(apps, 10)
        add(btns, 12)

        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.background = a.rounded(C_CARD, 28)
        root.setPadding(a.dp(22), a.dp(20), a.dp(22), a.dp(20))
        root.addView(head, LinearLayout.LayoutParams(a.MATCH, a.WRAP))
        val body = LinearLayout(a)
        body.orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        body.gravity = Gravity.CENTER
        body.addView(ring, LinearLayout.LayoutParams(a.dp(280), a.dp(280)))
        val sp = LinearLayout.LayoutParams(a.dp(290), a.WRAP)
        if (land) sp.leftMargin = a.dp(18)
        body.addView(side, sp)
        val bp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        bp.topMargin = a.dp(8)
        root.addView(body, bp)

        refresh()
        val scroll = ScrollView(a)
        scroll.addView(root)
        val dlg = AlertDialog.Builder(a).setView(scroll).create()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        cur = dlg
        dlg.window?.setGravity(Gravity.CENTER)
        dlg.show()
        val width = a.dp(if (land) 632 else 334)
        dlg.window?.setLayout(minOf(width, a.resources.displayMetrics.widthPixels), a.WRAP)
    }

    /** Ek saath kai apps chunne wali list: icons, search, landscape mein do column (chune hue upar). */
    private fun pickApps(a: MainActivity, title: String, have: Set<String>, back: () -> Unit, save: (Set<String>) -> Unit) {
        val pm = a.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(i, 0)
            .filter { it.activityInfo.packageName != a.packageName && it.activityInfo.packageName != "com.android.settings" }
            .distinctBy { it.activityInfo.packageName }
            .map { Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            .sortedWith(compareBy<Triple<String, String, android.graphics.drawable.Drawable>>({ it.second !in have }, { it.first.lowercase() }))
        val picked = HashSet(apps.map { it.second }.filter { it in have })
        var shown = apps
        val land = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val soft = (C_ORANGE and 0x00FFFFFF) or 0x1F000000

        val count = text(a, "", 13f, Color.WHITE, true)
        count.background = a.rounded(C_ORANGE, 14)
        count.setPadding(a.dp(12), a.dp(5), a.dp(12), a.dp(5))
        fun showCount() { count.text = "${picked.size} selected" }

        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int): Any = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val app = shown[position]
                val on = app.second in picked
                val item = LinearLayout(a)
                item.gravity = Gravity.CENTER_VERTICAL
                item.background = a.rounded(if (on) soft else C_CARD, 18)
                item.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                val iv = android.widget.ImageView(a)
                iv.setImageDrawable(app.third)
                item.addView(iv, LinearLayout.LayoutParams(a.dp(34), a.dp(34)))
                val name = text(a, app.first, 15f, C_TXT, on)
                name.maxLines = 1
                name.ellipsize = android.text.TextUtils.TruncateAt.END
                name.setPadding(a.dp(12), 0, a.dp(8), 0)
                item.addView(name, LinearLayout.LayoutParams(0, a.WRAP, 1f))
                val tick = text(a, if (on) "✓" else "", 13f, Color.WHITE, true)
                tick.gravity = Gravity.CENTER
                tick.background = a.rounded(if (on) C_ORANGE else C_TILE, 12)
                item.addView(tick, LinearLayout.LayoutParams(a.dp(24), a.dp(24)))
                return item
            }
        }

        val grid = android.widget.GridView(a)
        grid.numColumns = if (land) 2 else 1
        grid.horizontalSpacing = a.dp(8)
        grid.verticalSpacing = a.dp(6)
        grid.selector = ColorDrawable(Color.TRANSPARENT)
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, pos, _ ->
            val p = shown[pos].second
            if (!picked.remove(p)) picked.add(p)
            showCount()
            adapter.notifyDataSetChanged()
        }

        val search = android.widget.EditText(a)
        search.hint = "Search apps"
        search.textSize = 15f
        search.setTextColor(C_TXT)
        search.setHintTextColor(a.C_DIMTXT)
        search.setSingleLine()
        search.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        search.background = a.rounded(C_TILE, 18)
        search.setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(q: CharSequence?, start: Int, c: Int, after: Int) {}
            override fun onTextChanged(q: CharSequence?, start: Int, before: Int, c: Int) {}
            override fun afterTextChanged(q: android.text.Editable?) {
                val key = q.toString().trim()
                shown = apps.filter { it.first.contains(key, true) }
                adapter.notifyDataSetChanged()
            }
        })

        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.background = a.rounded(C_CARD, 28)
        root.setPadding(a.dp(20), a.dp(18), a.dp(20), a.dp(18))
        val head = LinearLayout(a)
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(text(a, title, 21f, C_TXT, true), LinearLayout.LayoutParams(0, a.WRAP, 1f))
        head.addView(count)
        root.addView(head)
        val slp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        slp.topMargin = a.dp(12)
        root.addView(search, slp)
        val high = minOf(a.dp(330), a.resources.displayMetrics.heightPixels / 2)
        val glp = LinearLayout.LayoutParams(a.MATCH, high)
        glp.topMargin = a.dp(10)
        root.addView(grid, glp)

        val dlg = AlertDialog.Builder(a).setView(root).create()
        val btns = LinearLayout(a)
        val bl = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        bl.rightMargin = a.dp(6)
        val br = LinearLayout.LayoutParams(0, a.WRAP, 1f)
        br.leftMargin = a.dp(6)
        btns.addView(button(a, "Cancel", C_LINE, C_TXT) { dlg.cancel() }, bl)
        btns.addView(button(a, "Save", C_ORANGE, Color.WHITE) {
            dlg.dismiss()
            save(picked.toSet())
        }, br)
        val blp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
        blp.topMargin = a.dp(14)
        root.addView(btns, blp)

        showCount()
        dlg.setOnCancelListener { back() }
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.window?.setGravity(Gravity.CENTER)
        dlg.show()
        val wide = a.dp(if (land) 600 else 340)
        dlg.window?.setLayout(minOf(wide, a.resources.displayMetrics.widthPixels), a.WRAP)
    }
}
