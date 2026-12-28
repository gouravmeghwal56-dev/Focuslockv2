package com.focuslock.app

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Process
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** Daily time limits for apps (YouTube, Instagram ...). Usage comes from Android "Usage access". */
object Limits {
    private fun p(c: Context) = c.getSharedPreferences("limits", Context.MODE_PRIVATE)

    const val DEFAULT_MIN = 30

    const val LIMIT = 0
    const val EARN = 1
    const val BLOCK = 2
    const val WAIT_MS = 10 * 60_000L
    const val READY_MS = 12 * 60 * 60_000L   // unlock hone ke baad 12 ghante tak khula

    /** List ki saari apps (toggle OFF wali bhi). */
    fun allPkgs(c: Context): Set<String> = HashSet(p(c).getStringSet("pkgs", emptySet()) ?: emptySet())
    private fun offSet(c: Context): Set<String> = HashSet(p(c).getStringSet("off", emptySet()) ?: emptySet())

    /** Jin par rule abhi chalu hai (BlockService inhi ko check karta hai). */
    fun pkgs(c: Context): Set<String> = allPkgs(c) - offSet(c)
    fun isOn(c: Context, pkg: String) = pkg !in offSet(c)

    fun mode(c: Context, pkg: String) = p(c).getInt("mode_$pkg", LIMIT)
    fun limitMin(c: Context, pkg: String): Int = p(c).getInt("lim_$pkg", DEFAULT_MIN)

    /** Rule lagao / badlo / toggle. */
    fun setRule(c: Context, pkg: String, mode: Int, on: Boolean, min: Int = limitMin(c, pkg)) {
        leaveEarn(c, pkg)
        p(c).edit()
            .putStringSet("pkgs", allPkgs(c) + pkg)
            .putStringSet("off", if (on) offSet(c) - pkg else offSet(c) + pkg)
            .putInt("mode_$pkg", mode)
            .putInt("lim_$pkg", min)
            .remove("ease_$pkg")
            .apply()
        enterEarn(c, pkg)
    }

    fun removeLimit(c: Context, pkg: String) {
        leaveEarn(c, pkg)
        p(c).edit().putStringSet("pkgs", allPkgs(c) - pkg).putStringSet("off", offSet(c) - pkg)
            .remove("lim_$pkg").remove("mode_$pkg").remove("ease_$pkg").apply()
    }

    // Earn / Block ko dheela karne se pehle 10 min ka wait
    fun easeAt(c: Context, pkg: String) = p(c).getLong("ease_$pkg", 0L)
    fun askEase(c: Context, pkg: String) {
        p(c).edit().putLong("ease_$pkg", System.currentTimeMillis() + WAIT_MS).apply()
    }

    // ---------- Kamaye time ka hisab ----------
    private fun usedMs(c: Context, pkg: String) = usedToday(c, setOf(pkg))[pkg] ?: 0L

    private fun base(c: Context, pkg: String): Long {
        val x = (p(c).getString("base_$pkg", "") ?: "").split("|")
        return if (x.size == 2 && x[0] == dayStr()) x[1].toLong() else 0L
    }

    private fun spentSaved(c: Context): Long =
        if (p(c).getString("sp_day", "") == dayStr()) p(c).getLong("sp_ms", 0L) else 0L

    private fun leaveEarn(c: Context, pkg: String) {
        if (pkg !in pkgs(c) || mode(c, pkg) != EARN) return
        val add = (usedMs(c, pkg) - base(c, pkg)).coerceAtLeast(0L)
        p(c).edit().putLong("sp_ms", spentSaved(c) + add).putString("sp_day", dayStr()).apply()
    }

    private fun enterEarn(c: Context, pkg: String) {
        if (pkg !in pkgs(c) || mode(c, pkg) != EARN) return
        p(c).edit().putString("base_$pkg", dayStr() + "|" + usedMs(c, pkg)).apply()
    }

    fun earnedLeftMs(c: Context): Long {
        if (!hasAccess(c)) return 0L
        val apps = pkgs(c).filter { mode(c, it) == EARN }.toSet()
        val used = usedToday(c, apps)
        var spent = spentSaved(c)
        for (k in apps) spent += ((used[k] ?: 0L) - base(c, k)).coerceAtLeast(0L)
        return (rewardMin(c) * 60_000L - spent).coerceAtLeast(0L)
    }

    /** Is app ki apni roz ki limit (milliseconds). Reward alag pool hai, neeche reached() me judta hai. */
    fun limitMs(c: Context, pkg: String): Long = limitMin(c, pkg) * 60_000L

    fun fmtMin(min: Int): String {
        val h = min / 60
        val m = min % 60
        return if (h == 0) "${m}m" else if (m == 0) "${h}h" else "${h}h ${m}m"
    }

    @Suppress("DEPRECATION")
    fun hasAccess(c: Context): Boolean {
        return try {
            val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            false
        }
    }

    /** Aaj (raat 12 baje se ab tak) har app kitni der screen par raha. */
    @Suppress("DEPRECATION")
    fun usedToday(c: Context, only: Set<String>): Map<String, Long> {
        val out = HashMap<String, Long>()
        if (only.isEmpty() || !hasAccess(c)) return out
        try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val now = System.currentTimeMillis()
            val ev = usm.queryEvents(cal.timeInMillis, now)
            val e = UsageEvents.Event()
            val open = HashMap<String, Long>()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                val pkg = e.packageName ?: continue
                if (pkg !in only) continue
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    if (!open.containsKey(pkg)) open[pkg] = e.timeStamp
                } else if (e.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    val st = open.remove(pkg)
                    if (st != null && e.timeStamp > st) out[pkg] = (out[pkg] ?: 0L) + (e.timeStamp - st)
                }
            }
            for ((pkg, st) in open) {
                if (now > st) out[pkg] = (out[pkg] ?: 0L) + (now - st)
            }
        } catch (e: Exception) {
        }
        return out
    }

    // ---------- Reward minutes ----------
    // Har poore 1 ghante par 15 min. Beech me chhoda to kuch nahi.
    // Usi din ke liye, sirf Earn wali apps par chalta hai.
    const val MAX_REWARD_PER_SESSION = 15

    private fun dayStr(): String {
        val cal = Calendar.getInstance()
        return "" + cal.get(Calendar.YEAR) + "_" + cal.get(Calendar.DAY_OF_YEAR)
    }

    /** Aaj kul kitne reward minutes mile. */
    fun rewardMin(c: Context): Int {
        if (p(c).getString("rw_day", "") != dayStr()) return 0
        return p(c).getInt("rw_min", 0)
    }

    /** Session poora khatam hua ho to reward do (ek session ka sirf ek baar). */
    fun settleReward(c: Context) {
        val until = Store.until(c)
        if (until <= 0L || System.currentTimeMillis() < until) return
        if (p(c).getLong("rw_settled", 0L) == until) return
        // har poora 1 ghanta = 15 min
        val earn = Store.sessionMinutes(c) / 60 * MAX_REWARD_PER_SESSION
        p(c).edit().putLong("rw_settled", until).apply()
        if (earn > 0) {
            p(c).edit().putString("rw_day", dayStr()).putInt("rw_min", rewardMin(c) + earn).apply()
        }
    }

    fun rewardLeftMin(c: Context): Int = ((earnedLeftMs(c) + 59_999L) / 60_000L).toInt()

    fun reached(c: Context, pkg: String): Boolean {
        settleReward(c)
        if (pkg !in pkgs(c)) return false
        return when (mode(c, pkg)) {
            BLOCK -> true
            EARN -> earnedLeftMs(c) <= 0L
            else -> usedMs(c, pkg) >= limitMs(c, pkg)
        }
    }
}

/** Progress bar: orange fill on a soft track. */
class LimitBarView(ctx: Context, private val frac: Float, private val fill: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var shown = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val an = ValueAnimator.ofFloat(0f, 1f)
        an.startDelay = 250L
        an.duration = 700L
        an.interpolator = DecelerateInterpolator(1.8f)
        an.addUpdateListener {
            shown = it.animatedValue as Float
            invalidate()
        }
        an.start()
        anim = an
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val r = h / 2f
        paint.color = Color.parseColor("#DDD6D5")
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)
        val fw = w * frac.coerceIn(0f, 1f) * shown
        if (fw > 0f) {
            paint.color = fill
            rect.set(0f, 0f, maxOf(fw, h), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

/** Ret girti hai, phir hourglass palat jata hai. */
class HourglassArtView(ctx: Context) : QuoteArtView(ctx, "Your Time", "Deserves Better.") {
    private val path = Path()

    /** Hourglass ke kaanch ki outline (center 100, 91). */
    private fun glass() {
        path.reset()
        path.moveTo(62f, 34f)
        path.cubicTo(62f, 68f, 93f, 76f, 93f, 91f)
        path.cubicTo(93f, 106f, 62f, 114f, 62f, 148f)
        path.lineTo(138f, 148f)
        path.cubicTo(138f, 114f, 107f, 106f, 107f, 91f)
        path.cubicTo(107f, 76f, 138f, 68f, 138f, 34f)
        path.close()
    }

    override fun drawArt(c: Canvas, now: Long) {
        val fallMs = 6000L
        val flipMs = 900L
        val t = now % (fallMs + flipMs)
        val p = (t / fallMs.toFloat()).coerceIn(0f, 1f)          // kitni ret gir chuki
        val f = ((t - fallMs) / flipMs.toFloat()).coerceIn(0f, 1f)
        val flip = f * f * (3f - 2f * f)                          // smooth palatna

        shadow(c, 56f)

        // chamak wali 3 lines: halki si dhadakti hain
        val glow = Math.sin(now % 1400L / 1400.0 * 2.0 * Math.PI).toFloat() * 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = C_ORANGE
        c.drawLine(153f + glow, 30f - glow, 158f + glow, 17f - glow, paint)
        c.drawLine(161f + glow, 40f - glow, 175f + glow, 26f - glow, paint)
        c.drawLine(166f + glow, 52f - glow, 180f + glow, 46f - glow, paint)

        c.save()
        c.rotate(180f * flip, 100f, 91f)

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        glass()
        c.drawPath(path, paint)

        c.save()
        c.clipPath(path)
        paint.color = C_ORANGE
        // upar ki ret (neck par khatam hoti hai)
        if (p < 1f) c.drawRect(50f, 56f + 35f * p, 150f, 91f, paint)
        // neeche jama ret; palatte waqt neck ki taraf khisakti hai taaki loop smooth rahe
        val slide = 22f * flip
        if (p > 0f) c.drawRect(50f, 148f - 35f * p - slide, 150f, 148f - slide, paint)
        if (p < 1f) {
            c.drawRect(99f, 91f, 101f, 148f - 35f * p, paint)
            for (k in 0..3) {
                val gy = 93f + ((now % 600L) / 600f * 14f + k * 14f)
                if (gy < 146f - 35f * p) c.drawCircle(if (k % 2 == 0) 97.5f else 102.5f, gy, 1.4f, paint)
            }
        }
        c.restore()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = C_DARK
        glass()
        c.drawPath(path, paint)
        box(c, 52f, 22f, 148f, 35f, 6f, C_DARK)
        box(c, 52f, 147f, 148f, 160f, 6f, C_DARK)
        c.restore()
    }
}

/** Page 2: [Schedule | Limits] tabs. Schedule = Study First + Sleep Lock, Limits = app limits. */
object LimitsUi {
    var subTab = 1          // 0 = Schedule, 1 = Limits

    private class AppItem(val label: String, val pkg: String)

    // Left panel ke liye total usage (har second query na ho, isliye cache)
    private var cacheAt = 0L
    private var cacheMin = 0

    fun totalUsedMin(a: MainActivity, force: Boolean = false): Int {
        val now = System.currentTimeMillis()
        if (!force && now - cacheAt < 15_000L) return cacheMin
        val set = Limits.pkgs(a)
        val used = Limits.usedToday(a, set)
        var total = 0L
        for (v in used.values) total += v
        cacheMin = (total / 60_000L).toInt()
        cacheAt = now
        return cacheMin
    }

    private fun label(a: MainActivity, pkg: String): String =
        try {
            a.packageManager.getApplicationLabel(a.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }

    private fun card(a: MainActivity): LinearLayout {
        val c = LinearLayout(a)
        c.orientation = LinearLayout.VERTICAL
        c.background = a.rounded(C_CARD, 24)
        c.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        return c
    }

    private fun gap(a: MainActivity, h: Int = 10): View {
        val v = View(a)
        v.minimumHeight = a.dp(h)
        return v
    }

    /** Halke orange box ke andar icon. */
    private fun iconBox(a: MainActivity, icon: View): View {
        val holder = LinearLayout(a)
        holder.gravity = Gravity.CENTER
        holder.background = a.rounded((C_ORANGE and 0x00FFFFFF) or 0x1F000000, 14)
        holder.addView(icon, LinearLayout.LayoutParams(a.dp(26), a.dp(26)))
        val lp = LinearLayout.LayoutParams(a.dp(46), a.dp(46))
        lp.rightMargin = a.dp(14)
        holder.layoutParams = lp
        return holder
    }

    /** Ek simple card: icon, title, sub-text, tag (na ho to arrow), tap action. */
    private fun infoCard(a: MainActivity, icon: Int, title: String, sub: String, tag: String?, onClick: () -> Unit): View {
        val c = card(a)
        c.orientation = LinearLayout.HORIZONTAL
        c.gravity = Gravity.CENTER_VERTICAL
        c.addView(iconBox(a, ScheduleIconView(a, icon, C_ORANGE)))
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        val t = TextView(a)
        t.text = title
        t.textSize = 18f
        t.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        t.setTextColor(C_TXT)
        val s = TextView(a)
        s.text = sub
        s.textSize = 13f
        s.setTextColor(a.C_DIMTXT)
        col.addView(t)
        col.addView(s)
        c.addView(col, LinearLayout.LayoutParams(0, a.WRAP, 1f))
        if (tag != null) {
            val tg = TextView(a)
            tg.text = tag
            tg.textSize = 12f
            tg.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            tg.setTextColor(C_DARK)
            tg.background = a.rounded(C_SOFT, 12)
            tg.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4))
            c.addView(tg, LinearLayout.LayoutParams(a.WRAP, a.WRAP))
        } else {
            val arrow = TextView(a)
            arrow.text = "\u203A"
            arrow.textSize = 28f
            arrow.setTextColor(C_DARK)
            c.addView(arrow, LinearLayout.LayoutParams(a.WRAP, a.WRAP))
        }
        c.setOnClickListener { onClick() }
        pressEffect(c)
        return c
    }

    /** Tabs, sliding pill aur dono pages LimitsPager (Swipe.kt) sambhalta hai. */
    fun page(a: MainActivity): View =
        LimitsPager(a) { i -> if (i == 0) ScheduleUi.content(a) else limitsContent(a) }

    private fun limitsContent(a: MainActivity): View {
        val sv = ScrollView(a)
        sv.isVerticalScrollBarEnabled = false
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        sv.addView(col, ViewGroup.LayoutParams(a.MATCH, a.WRAP))

        // 1) Usage access chahiye
        if (!Limits.hasAccess(a)) {
            col.addView(infoCard(a, ScheduleIconView.LOCK, "Usage access needed", "Tap to allow, so FocusLock can read app usage", "Allow") {
                try {
                    a.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (e: Exception) {
                    a.toast("Open Settings > Apps > Special access > Usage access")
                }
            })
            col.addView(gap(a))
        }

        // 2) Meri apps: ek saaf list
        Limits.settleReward(a)
        val set = Limits.allPkgs(a).toList().sortedBy { label(a, it).lowercase() }
        val used = Limits.usedToday(a, set.toSet())
        val lc = card(a)
        val headRow = LinearLayout(a)
        headRow.gravity = Gravity.CENTER_VERTICAL
        headRow.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(8))
        headRow.addView(text(a, "My apps", 18f, C_TXT, true), LinearLayout.LayoutParams(0, a.WRAP, 1f))
        headRow.addView(text(a, Limits.fmtMin(Limits.rewardLeftMin(a)) + " earned", 14f, C_ORANGE, true))
        lc.addView(headRow)
        if (set.isEmpty()) {
            val empty = text(a, "No app yet. 1h full session = 15m earned.", 14f, a.C_DIMTXT, false)
            empty.setPadding(a.dp(4), a.dp(8), a.dp(4), a.dp(8))
            lc.addView(empty)
        }
        for (pkg in set) {
            val line = View(a)
            line.setBackgroundColor(C_LINE)
            lc.addView(line, LinearLayout.LayoutParams(a.MATCH, 1))
            lc.addView(appRow(a, pkg, ((used[pkg] ?: 0L) / 60_000L).toInt()))
        }
        val add = text(a, "+  Add app", 16f, C_ORANGE, true)
        add.gravity = Gravity.CENTER
        add.setOnClickListener { if (!locked(a)) pickApp(a) }
        pressEffect(add)
        lc.addView(add, LinearLayout.LayoutParams(a.MATCH, a.dp(48)))
        col.addView(lc)
        col.addView(gap(a))

        // 4) Week Lock (last step)
        col.addView(infoCard(a, ScheduleIconView.LOCK, "Week Lock", "Lock limits for 7 days", "Soon") {
            a.toast("Week Lock is coming in a later update")
        })
        col.addView(gap(a, 16))
        staggerIn(col)
        return sv
    }

    private fun text(a: MainActivity, t: String, size: Float, color: Int, bold: Boolean): TextView {
        val v = TextView(a)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        return v
    }

    /** Millis ko "11:17 AM" jaisa. */
    private fun timeAt(ms: Long): String {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        return clock12(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
    }

    private fun locked(a: MainActivity): Boolean {
        if (Store.sessionOn(a) && Store.strict(a)) {
            a.toast("Strict mode is ON, can't change right now")
            return true
        }
        return false
    }

    /** Rule dheela karna ho to: 10 min ruko, phir jab chaho badlo (dobara wait nahi). */
    private fun canEase(a: MainActivity, pkg: String): Boolean {
        if (!Limits.isOn(a, pkg)) return true
        val at = Limits.easeAt(a, pkg)
        val now = System.currentTimeMillis()
        if (at > 0L && now >= at && now <= at + Limits.READY_MS) return true
        if (now < at) {
            a.toast("Still locked. Unlocks at " + timeAt(at + 59_999L))
        } else {
            Limits.askEase(a, pkg)
            a.toast("Settings unlock at " + timeAt(Limits.easeAt(a, pkg) + 59_999L))
            a.onLimitsTabChanged()
        }
        return false
    }

    private fun appRow(a: MainActivity, pkg: String, usedMin: Int): View {
        val on = Limits.isOn(a, pkg)
        val mode = Limits.mode(a, pkg)
        val row = LinearLayout(a)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(a.dp(4), a.dp(12), a.dp(4), a.dp(12))
        val iv = ImageView(a)
        try {
            iv.setImageDrawable(a.packageManager.getApplicationIcon(pkg))
        } catch (e: Exception) {
        }
        iv.alpha = if (on) 1f else 0.4f
        row.addView(iv, LinearLayout.LayoutParams(a.dp(38), a.dp(38)))

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(a.dp(14), 0, a.dp(8), 0)
        col.addView(text(a, label(a, pkg), 16f, if (on) C_TXT else a.C_DIMTXT, false))
        val stat = text(a, "", 12f, a.C_DIMTXT, false)
        // countdown har second; khatam hote hi "Unlocked" dikhta hai
        val tick = object : Runnable {
            override fun run() {
                val at = Limits.easeAt(a, pkg)
                val now = System.currentTimeMillis()
                val left = (at - now + 999L) / 1000L
                val open = on && at > 0L && now >= at && now <= at + Limits.READY_MS
                stat.text = when {
                    !on -> "Off"
                    now < at -> String.format("Unlocks in %d:%02d", left / 60L, left % 60L)
                    open -> "Unlocked \u00B7 switch off or tap to change"
                    mode == Limits.BLOCK -> "Blocked"
                    mode == Limits.EARN -> "Earn to open"
                    else -> Limits.fmtMin(usedMin) + " of " + Limits.fmtMin(Limits.limitMin(a, pkg))
                }
                stat.setTextColor(if (open) C_ORANGE else a.C_DIMTXT)
                if (now < at) stat.postDelayed(this, 1000L)
            }
        }
        tick.run()
        col.addView(stat)
        row.addView(col, LinearLayout.LayoutParams(0, a.WRAP, 1f))

        val sw = SwitchView(a, on)
        sw.setOnClickListener {
            if (!locked(a) && (!on || canEase(a, pkg))) {
                Limits.setRule(a, pkg, mode, !on)
                a.onLimitsTabChanged()
            }
        }
        row.addView(sw, LinearLayout.LayoutParams(a.dp(40), a.dp(22)))
        row.setOnClickListener { if (!locked(a)) ruleSheet(a, pkg, false) }
        pressEffect(row)
        return row
    }

    /** App ka rule chuno: Limit / Earn / Block. */
    private fun ruleSheet(a: MainActivity, pkg: String, isNew: Boolean) {
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.background = a.rounded(C_CARD, 28)
        root.setPadding(a.dp(20), a.dp(18), a.dp(20), a.dp(18))
        root.minimumWidth = a.dp(300)
        root.addView(text(a, label(a, pkg), 20f, C_TXT, true))
        val dlg = AlertDialog.Builder(a).setView(root).create()
        fun option(title: String, sub: String, sel: Boolean, onTap: () -> Unit) {
            val b = LinearLayout(a)
            b.orientation = LinearLayout.VERTICAL
            b.background = a.rounded(if (sel) C_ORANGE else C_TILE, 18)
            b.setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
            b.addView(text(a, title, 16f, if (sel) Color.WHITE else C_TXT, true))
            b.addView(text(a, sub, 12f, if (sel) Color.WHITE else a.C_DIMTXT, false))
            b.setOnClickListener {
                dlg.dismiss()
                onTap()
            }
            pressEffect(b)
            val lp = LinearLayout.LayoutParams(a.MATCH, a.WRAP)
            lp.topMargin = a.dp(10)
            root.addView(b, lp)
        }
        val cur = if (isNew) -1 else Limits.mode(a, pkg)
        option("Limit", "Some minutes free every day", cur == Limits.LIMIT) {
            // pehle se Limit hai to dialog khulne do; wait sirf badhane par (Save mein check)
            if (isNew || cur == Limits.LIMIT || canEase(a, pkg)) editLimit(a, pkg)
        }
        option("Earn", "Opens only with earned time", cur == Limits.EARN) {
            if (isNew || cur == Limits.EARN || cur == Limits.LIMIT || canEase(a, pkg)) {
                Limits.setRule(a, pkg, Limits.EARN, true)
                a.onLimitsTabChanged()
            }
        }
        option("Block", "Never opens. 10 min wait to remove", cur == Limits.BLOCK) {
            Limits.setRule(a, pkg, Limits.BLOCK, true)
            a.onLimitsTabChanged()
        }
        if (!isNew) {
            option("Remove", "Take it off this list", false) {
                if (canEase(a, pkg)) {
                    Limits.removeLimit(a, pkg)
                    totalUsedMin(a, true)
                    a.onLimitsTabChanged()
                }
            }
        }
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
    }

    /** Hours + minutes (5 min steps) wala dialog. Save dabane par hi rule lagta hai. */
    private fun editLimit(a: MainActivity, pkg: String) {
        val cur = Limits.limitMin(a, pkg)
        val hp = NumberPicker(a)
        hp.minValue = 0
        hp.maxValue = 12
        hp.value = (cur / 60).coerceIn(0, 12)
        val mp = NumberPicker(a)
        mp.minValue = 0
        mp.maxValue = 11
        mp.displayedValues = Array(12) { String.format("%02d", it * 5) }
        mp.value = ((cur % 60) / 5).coerceIn(0, 11)

        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        row.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(4))
        fun unit(t: String): TextView {
            val tv = TextView(a)
            tv.text = t
            tv.textSize = 16f
            tv.setPadding(a.dp(8), 0, a.dp(18), 0)
            return tv
        }
        row.addView(hp)
        row.addView(unit("h"))
        row.addView(mp)
        row.addView(unit("min"))

        val b = AlertDialog.Builder(a)
            .setTitle(label(a, pkg) + " daily limit")
            .setView(row)
            .setPositiveButton("Save") { _, _ ->
                var total = hp.value * 60 + mp.value * 5
                if (total < 5) {
                    total = 5
                    a.toast("Minimum limit is 5 min")
                }
                val raising = pkg in Limits.pkgs(a) && Limits.mode(a, pkg) == Limits.LIMIT && total > Limits.limitMin(a, pkg)
                if (raising && !canEase(a, pkg)) return@setPositiveButton
                Limits.setRule(a, pkg, Limits.LIMIT, true, total)
                totalUsedMin(a, true)
                a.onLimitsTabChanged()
            }
            .setNegativeButton("Cancel", null)
        b.show()
    }

    private fun pickApp(a: MainActivity) {
        val pm = a.packageManager
        val have = Limits.allPkgs(a)
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val base = pm.queryIntentActivities(i, 0)
            .map { AppItem(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != a.packageName && it.pkg !in have }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
        var shown: List<AppItem> = base
        var dlg: AlertDialog? = null

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(a.dp(12), a.dp(8), a.dp(12), 0)
        val search = EditText(a)
        search.hint = "Search app"
        search.isSingleLine = true
        col.addView(search)
        val lv = ListView(a)
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int): Any = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, parent: ViewGroup?): View {
                val item = shown[i]
                val row = (v as? LinearLayout) ?: LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(a.dp(8), a.dp(6), a.dp(8), a.dp(6))
                    addView(ImageView(a), LinearLayout.LayoutParams(a.dp(40), a.dp(40)))
                    val tv = TextView(a)
                    tv.textSize = 16f
                    tv.setPadding(a.dp(12), 0, a.dp(8), 0)
                    addView(tv, LinearLayout.LayoutParams(0, a.WRAP, 1f))
                }
                try {
                    (row.getChildAt(0) as ImageView).setImageDrawable(pm.getApplicationIcon(item.pkg))
                } catch (e: Exception) {
                }
                (row.getChildAt(1) as TextView).text = item.label
                return row
            }
        }
        lv.adapter = ad
        lv.setOnItemClickListener { _, _, pos, _ ->
            val item = shown[pos]
            dlg?.dismiss()
            ruleSheet(a, item.pkg, true)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString() ?: ""
                shown = if (q.isBlank()) base else base.filter { it.label.contains(q, ignoreCase = true) }
                ad.notifyDataSetChanged()
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, n: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
        col.addView(lv, LinearLayout.LayoutParams(a.MATCH, a.dp(360)))
        dlg = AlertDialog.Builder(a)
            .setTitle("Add app")
            .setView(col)
            .setNegativeButton("Cancel", null)
            .create()
        dlg?.show()
    }
}
