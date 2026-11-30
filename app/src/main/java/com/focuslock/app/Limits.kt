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
import android.widget.FrameLayout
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

    fun pkgs(c: Context): Set<String> = HashSet(p(c).getStringSet("pkgs", emptySet()) ?: emptySet())
    fun limitMin(c: Context, pkg: String): Int = p(c).getInt("lim_$pkg", DEFAULT_MIN)

    fun setLimit(c: Context, pkg: String, min: Int) {
        p(c).edit().putStringSet("pkgs", pkgs(c) + pkg).putInt("lim_$pkg", min).apply()
    }

    fun removeLimit(c: Context, pkg: String) {
        p(c).edit().putStringSet("pkgs", pkgs(c) - pkg).remove("lim_$pkg").apply()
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
    // Session poora khatam hua to session ke minutes ka 1/4 (max 15). Beech me chhoda to kuch nahi.
    // Reward usi din ke liye hai, kisi bhi limited app par chalta hai.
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
        val earn = minOf(MAX_REWARD_PER_SESSION, Store.sessionMinutes(c) / 4)
        p(c).edit().putLong("rw_settled", until).apply()
        if (earn > 0) {
            p(c).edit().putString("rw_day", dayStr()).putInt("rw_min", rewardMin(c) + earn).apply()
        }
    }

    /** Sab limited apps ka limit se upar ka total time (ms). */
    fun overMs(c: Context): Long {
        val set = pkgs(c)
        if (set.isEmpty()) return 0L
        val used = usedToday(c, set)
        var over = 0L
        for (k in set) over += maxOf(0L, (used[k] ?: 0L) - limitMs(c, k))
        return over
    }

    fun rewardLeftMin(c: Context): Int {
        val left = rewardMin(c) * 60_000L - overMs(c)
        return (left.coerceAtLeast(0L) / 60_000L).toInt()
    }

    fun reached(c: Context, pkg: String): Boolean {
        settleReward(c)
        val set = pkgs(c)
        if (pkg !in set) return false
        val used = usedToday(c, set)
        if ((used[pkg] ?: 0L) < limitMs(c, pkg)) return false
        var over = 0L
        for (k in set) over += maxOf(0L, (used[k] ?: 0L) - limitMs(c, k))
        return over >= rewardMin(c) * 60_000L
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

    fun page(a: MainActivity): View {
        // FrameLayout: upar tabs (fixed height), uske neeche content poori jagah leta hai
        val outer = FrameLayout(a)

        // ---- top tabs: Schedule | Limits ----
        val tabs = LinearLayout(a)
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.background = a.rounded(C_CARD, 28)
        tabs.setPadding(a.dp(5), a.dp(5), a.dp(5), a.dp(5))
        val names = arrayOf("Schedule", "Limits")
        for (i in 0..1) {
            val sel = subTab == i
            val tab = LinearLayout(a)
            tab.gravity = Gravity.CENTER
            val tint = if (sel) Color.WHITE else C_TXT
            val icon: View = if (i == 0) {
                ScheduleIconView(a, ScheduleIconView.CALENDAR, tint)
            } else {
                LineIconView(a, LineIconView.LAYERS).also { it.tint = tint }
            }
            val ilp = LinearLayout.LayoutParams(a.dp(22), a.dp(22))
            ilp.rightMargin = a.dp(10)
            tab.addView(icon, ilp)
            val tv = TextView(a)
            tv.text = names[i]
            tv.textSize = 16f
            tv.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            tv.setTextColor(tint)
            tab.addView(tv)
            tab.background = a.rounded(if (sel) C_ORANGE else Color.TRANSPARENT, 24)
            tab.setOnClickListener {
                if (subTab != i) {
                    subTab = i
                    a.onLimitsTabChanged()
                }
            }
            val lp = LinearLayout.LayoutParams(0, a.dp(46), 1f)
            lp.setMargins(a.dp(2), 0, a.dp(2), 0)
            tabs.addView(tab, lp)
        }
        outer.addView(tabs, FrameLayout.LayoutParams(a.MATCH, a.dp(56)))

        val content = if (subTab == 0) ScheduleUi.content(a) else limitsContent(a)
        val clp = FrameLayout.LayoutParams(a.MATCH, a.MATCH)
        clp.topMargin = a.dp(64)
        outer.addView(content, clp)
        return outer
    }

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

        // 2) Reward
        Limits.settleReward(a)
        val earned = Limits.rewardMin(a)
        val rewardSub = if (earned == 0) "1h focus \u2192 up to 15m"
            else "Left " + Limits.rewardLeftMin(a) + "m of " + earned + "m today"
        val rewardTag = if (earned == 0) null else Limits.fmtMin(Limits.rewardLeftMin(a))
        col.addView(infoCard(a, ScheduleIconView.GIFT, "Reward", rewardSub, rewardTag) {
            a.toast("Finish a full session: 1h = 15m reward. Quit early = no reward")
        })
        col.addView(gap(a))

        // 3) App Limits
        val set = Limits.pkgs(a).toList().sortedBy { label(a, it).lowercase() }
        val used = Limits.usedToday(a, set.toSet())
        val lc = card(a)
        val head = TextView(a)
        head.text = "App Limits"
        head.textSize = 18f
        head.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        head.setTextColor(C_TXT)
        val headRow = LinearLayout(a)
        headRow.orientation = LinearLayout.HORIZONTAL
        headRow.gravity = Gravity.CENTER_VERTICAL
        headRow.setPadding(0, 0, 0, a.dp(6))
        headRow.addView(iconBox(a, LineIconView(a, LineIconView.LAYERS).also { it.tint = C_ORANGE }))
        headRow.addView(head)
        lc.addView(headRow)

        if (set.isEmpty()) {
            val empty = TextView(a)
            empty.text = "No app yet. Tap Add App and set a daily limit."
            empty.textSize = 14f
            empty.setTextColor(a.C_DIMTXT)
            empty.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(10))
            lc.addView(empty)
        }
        for (pkg in set) {
            val lim = Limits.limitMin(a, pkg)
            val usedMin = ((used[pkg] ?: 0L) / 60_000L).toInt()
            lc.addView(appRow(a, pkg, usedMin, lim))
            lc.addView(gap(a, 8))
        }

        val add = TextView(a)
        add.text = "+  Add App"
        add.textSize = 16f
        add.gravity = Gravity.CENTER
        add.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        add.setTextColor(C_ORANGE)
        add.background = a.rounded(Color.parseColor("#FDE9DD"), 22)
        add.setOnClickListener { pickApp(a) }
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

    private fun appRow(a: MainActivity, pkg: String, usedMin: Int, limMin: Int): View {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = a.rounded((C_TILE and 0x00FFFFFF) or 0x59000000, 18)
        row.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))

        val iv = ImageView(a)
        try {
            iv.setImageDrawable(a.packageManager.getApplicationIcon(pkg))
        } catch (e: Exception) {
        }
        row.addView(iv, LinearLayout.LayoutParams(a.dp(44), a.dp(44)))

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(a.dp(12), 0, a.dp(6), 0)
        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        val name = TextView(a)
        name.text = label(a, pkg)
        name.textSize = 17f
        name.maxLines = 1
        name.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        name.setTextColor(C_TXT)
        val time = TextView(a)
        time.text = Limits.fmtMin(usedMin) + " / " + Limits.fmtMin(limMin)
        time.textSize = 15f
        val over = usedMin >= limMin
        time.setTextColor(if (over) Color.parseColor("#D93025") else C_TXT)
        top.addView(name, LinearLayout.LayoutParams(0, a.WRAP, 1f))
        top.addView(time, LinearLayout.LayoutParams(a.WRAP, a.WRAP))
        col.addView(top)
        val frac = if (limMin > 0) usedMin.toFloat() / limMin.toFloat() else 1f
        val bar = LimitBarView(a, frac, if (over) Color.parseColor("#D93025") else C_ORANGE)
        val bl = LinearLayout.LayoutParams(a.MATCH, a.dp(8))
        bl.topMargin = a.dp(8)
        col.addView(bar, bl)
        row.addView(col, LinearLayout.LayoutParams(0, a.WRAP, 1f))

        val arrow = TextView(a)
        arrow.text = "\u203A"
        arrow.textSize = 26f
        arrow.setTextColor(a.C_DIMTXT)
        row.addView(arrow, LinearLayout.LayoutParams(a.WRAP, a.WRAP))

        row.setOnClickListener { editLimit(a, pkg, false) }
        pressEffect(row)
        return row
    }

    /** Hours + minutes (5 min steps) wala dialog. Naye app par Save dabane par hi add hota hai. */
    private fun editLimit(a: MainActivity, pkg: String, isNew: Boolean) {
        val cur = if (isNew) Limits.DEFAULT_MIN else Limits.limitMin(a, pkg)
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
                Limits.setLimit(a, pkg, total)
                totalUsedMin(a, true)
                a.onLimitsTabChanged()
            }
            .setNegativeButton("Cancel", null)
        if (!isNew) {
            b.setNeutralButton("Remove") { _, _ ->
                Limits.removeLimit(a, pkg)
                totalUsedMin(a, true)
                a.onLimitsTabChanged()
            }
        }
        b.show()
    }

    private fun pickApp(a: MainActivity) {
        val pm = a.packageManager
        val have = Limits.pkgs(a)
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
            editLimit(a, item.pkg, true)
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
            .setTitle("Add app limit")
            .setView(col)
            .setNegativeButton("Cancel", null)
            .create()
        dlg?.show()
    }
}
