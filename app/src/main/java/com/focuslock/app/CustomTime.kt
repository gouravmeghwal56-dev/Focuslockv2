package com.focuslock.app

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** Custom time popup (Duration / Until), recent times aur "Ends at" ke helpers. */

internal fun MainActivity.dur(min: Int) =
    if (min < 60) "${min}m" else if (min % 60 == 0) "${min / 60}h" else "${min / 60}h ${min % 60}m"
internal fun MainActivity.timeOf(ms: Long): String {
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    return clock12(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
}
internal fun MainActivity.isToday(ms: Long): Boolean {
    val c = Calendar.getInstance()
    val today = c.get(Calendar.DAY_OF_YEAR)
    c.timeInMillis = ms
    return c.get(Calendar.DAY_OF_YEAR) == today
}
internal fun MainActivity.minsTo(ms: Long) = ((ms - System.currentTimeMillis() + 59_999L) / 60_000L).toInt()
/** Agli baar ghadi mein ye time kab aayega (aaj ya kal). */
internal fun MainActivity.nextAt(minOfDay: Int): Long {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, minOfDay / 60)
    c.set(Calendar.MINUTE, minOfDay % 60)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
    return c.timeInMillis
}

/** Until mode: time beetne ke saath duration kam hoti rahe. Time nikal gaya to normal mode. */
internal fun MainActivity.syncUntil() {
    if (untilAt == 0L || Store.active(this)) return
    val left = minsTo(untilAt)
    if (left < 1) {
        untilAt = 0L
        durMin = 180
        refreshDur(false)
    } else if (left != durMin) {
        durMin = left
        refreshDur(false)
    }
}

// Pichle 3 custom time: "d:90" = 90 minute, "u:960" = 4:00 PM tak
internal fun MainActivity.recents(): List<String> =
    (guidePrefs().getString("recent_times", "") ?: "").split(",").filter { it.isNotBlank() }
internal fun MainActivity.addRecent(v: String) {
    val l = (listOf(v) + recents().filter { it != v }).take(3)
    guidePrefs().edit().putString("recent_times", l.joinToString(",")).apply()
}
internal fun MainActivity.isPreset() = untilAt == 0L && (durMin == 15 || durMin == 45 || durMin == 180)

internal fun MainActivity.customText(): CharSequence = when {
    isPreset() -> twoLine("Set", "Custom time")
    untilAt > 0L -> twoLine(dur(durMin), "Until " + timeOf(untilAt))
    else -> twoLine(dur(durMin), "Custom")
}

internal fun MainActivity.customDialog() {
    val origDur = durMin
    val origUntil = untilAt
    var untilMode = untilAt > 0L
    var confirmed = false

    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.gravity = Gravity.CENTER_HORIZONTAL
    root.setPadding(dp(22), dp(18), dp(22), dp(16))
    root.background = rounded(C_BG, 28)

    val title = TextView(this)
    title.text = "Custom time"
    title.textSize = 16f
    title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    title.setTextColor(C_DARK)
    root.addView(title, LinearLayout.LayoutParams(WRAP, WRAP))

    // scroll wheels: HRS | MIN  (infinite: 24 -> 00 and 59 -> 00)
    val wheels = LinearLayout(this)
    wheels.orientation = LinearLayout.HORIZONTAL
    wheels.gravity = Gravity.CENTER
    fun picker(max: Int, cur: Int): android.widget.NumberPicker {
        val np = android.widget.NumberPicker(this)
        np.minValue = 0
        np.maxValue = max
        np.value = cur
        np.wrapSelectorWheel = true
        np.setFormatter { String.format("%02d", it) }
        np.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        return np
    }
    val ph = picker(24, (durMin / 60).coerceIn(0, 24))
    val pm = picker(59, if (durMin / 60 >= 24) 0 else durMin % 60)
    fun label(t: String): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = 11f
        tv.letterSpacing = 0.2f
        tv.setTextColor(C_DIMTXT)
        tv.gravity = Gravity.CENTER
        return tv
    }
    fun col(lbl: String, np: android.widget.NumberPicker): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(label(lbl), LinearLayout.LayoutParams(WRAP, WRAP))
        c.addView(np, LinearLayout.LayoutParams(dp(90), dp(130)))
        return c
    }
    val sep = TextView(this)
    sep.text = ":"
    sep.textSize = 26f
    sep.setTextColor(C_DARK)
    sep.gravity = Gravity.CENTER
    wheels.addView(col("HRS", ph), LinearLayout.LayoutParams(WRAP, WRAP))
    wheels.addView(sep, LinearLayout.LayoutParams(dp(28), WRAP))
    wheels.addView(col("MIN", pm), LinearLayout.LayoutParams(WRAP, WRAP))
    val wLp = LinearLayout.LayoutParams(WRAP, WRAP)
    wLp.topMargin = dp(6)
    val durBox = LinearLayout(this)
    durBox.orientation = LinearLayout.VERTICAL
    durBox.gravity = Gravity.CENTER_HORIZONTAL
    durBox.addView(wheels, wLp)

    // Until box: end time chuno (12 ghante, AM / PM)
    val untilBox = LinearLayout(this)
    untilBox.orientation = LinearLayout.VERTICAL
    untilBox.gravity = Gravity.CENTER_HORIZONTAL
    val startCal = Calendar.getInstance()
    if (untilAt > 0L) startCal.timeInMillis = untilAt else startCal.add(Calendar.HOUR_OF_DAY, 1)
    val h24 = startCal.get(Calendar.HOUR_OF_DAY)
    var isPm = h24 >= 12
    val uh = picker(12, if (h24 % 12 == 0) 12 else h24 % 12)
    uh.minValue = 1
    val um = picker(59, if (untilAt > 0L) startCal.get(Calendar.MINUTE) else 0)
    fun untilMin() = (uh.value % 12) * 60 + um.value + if (isPm) 720 else 0
    val uWheels = LinearLayout(this)
    uWheels.orientation = LinearLayout.HORIZONTAL
    uWheels.gravity = Gravity.CENTER
    uWheels.addView(col("HOUR", uh), LinearLayout.LayoutParams(WRAP, WRAP))
    uWheels.addView(col("MIN", um), LinearLayout.LayoutParams(WRAP, WRAP))
    val ampm = LinearLayout(this)
    ampm.orientation = LinearLayout.VERTICAL
    val amBtn = TextView(this)
    amBtn.text = "AM"
    val pmBtn = TextView(this)
    pmBtn.text = "PM"
    for (x in listOf(amBtn, pmBtn)) {
        x.textSize = 14f
        x.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        x.gravity = Gravity.CENTER
        val lp = LinearLayout.LayoutParams(dp(62), dp(40))
        lp.setMargins(dp(10), dp(4), 0, dp(4))
        ampm.addView(x, lp)
    }
    uWheels.addView(ampm, LinearLayout.LayoutParams(WRAP, WRAP))
    untilBox.addView(uWheels, LinearLayout.LayoutParams(WRAP, WRAP))

    val ok = TextView(this)
    fun total() = ph.value * 60 + pm.value

    val summary = TextView(this)
    fun refresh() {
        // 24h = max, so minutes must be 00 there
        if (ph.value == 24 && pm.value != 0) pm.value = 0
        for ((x, sel) in listOf(amBtn to !isPm, pmBtn to isPm)) {
            x.setTextColor(if (sel) Color.WHITE else C_DARK)
            x.background = rounded(if (sel) C_PRIMARY else C_TILE, 18)
        }
        val end = if (untilMode) nextAt(untilMin()) else 0L
        val t = if (untilMode) minsTo(end) else total()
        ok.alpha = if (t in 1..1440) 1f else 0.4f
        summary.text = if (untilMode) {
            dur(t) + " · ends " + timeOf(end) + if (isToday(end)) " today" else " tomorrow"
        } else {
            "Max 24 hours"
        }
        // live update on the main page behind the dialog
        if (t in 1..1440 && (t != durMin || end != untilAt)) {
            untilAt = end
            durMin = t
            refreshDur(false)
            updateLeft()
        }
    }
    uh.setOnValueChangedListener { _, _, _ -> refresh() }
    um.setOnValueChangedListener { _, _, _ -> refresh() }
    amBtn.setOnClickListener { isPm = false; refresh() }
    pmBtn.setOnClickListener { isPm = true; refresh() }
    ph.setOnValueChangedListener { _, _, nv ->
        if (nv == 24) pm.value = 0
        refresh()
    }
    pm.setOnValueChangedListener { _, _, _ ->
        if (ph.value == 24) pm.value = 0
        refresh()
    }

    // quick chips: +5m +10m +30m +1h
    val chips = LinearLayout(this)
    chips.orientation = LinearLayout.HORIZONTAL
    chips.gravity = Gravity.CENTER
    for ((txt, add) in listOf("+5m" to 5, "+10m" to 10, "+30m" to 30, "+1h" to 60)) {
        val ch = TextView(this)
        ch.text = txt
        ch.textSize = 14f
        ch.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ch.setTextColor(C_DARK)
        ch.gravity = Gravity.CENTER
        ch.background = rounded(C_TILE, 18)
        ch.setOnClickListener {
            val t = (total() + add).coerceAtMost(1440)
            ph.value = t / 60
            pm.value = if (t >= 1440) 0 else t % 60
            refresh()
        }
        val lp = LinearLayout.LayoutParams(dp(62), dp(38))
        lp.leftMargin = dp(4)
        lp.rightMargin = dp(4)
        chips.addView(ch, lp)
    }
    val cLp = LinearLayout.LayoutParams(WRAP, WRAP)
    cLp.topMargin = dp(10)
    durBox.addView(chips, cLp)

    // Until ke quick buttons: agle 3 poore ghante
    val hourChips = LinearLayout(this)
    hourChips.orientation = LinearLayout.HORIZONTAL
    hourChips.gravity = Gravity.CENTER
    val nowH = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    for (k in 1..3) {
        val h = (nowH + k) % 24
        val ch = TextView(this)
        ch.text = clock12(h * 60).replace(":00", "")
        ch.textSize = 14f
        ch.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ch.setTextColor(C_DARK)
        ch.gravity = Gravity.CENTER
        ch.background = rounded(C_TILE, 18)
        ch.setOnClickListener {
            uh.value = if (h % 12 == 0) 12 else h % 12
            um.value = 0
            isPm = h >= 12
            refresh()
        }
        val lp = LinearLayout.LayoutParams(dp(78), dp(38))
        lp.leftMargin = dp(4)
        lp.rightMargin = dp(4)
        hourChips.addView(ch, lp)
    }
    val ucLp = LinearLayout.LayoutParams(WRAP, WRAP)
    ucLp.topMargin = dp(10)
    untilBox.addView(hourChips, ucLp)

    // Duration | Until tabs
    val tabs = LinearLayout(this)
    tabs.orientation = LinearLayout.HORIZONTAL
    tabs.background = rounded(C_TILE, 20)
    tabs.setPadding(dp(4), dp(4), dp(4), dp(4))
    val tabDur = TextView(this)
    tabDur.text = "Duration"
    val tabUntil = TextView(this)
    tabUntil.text = "Until"
    fun styleTabs() {
        for ((x, sel) in listOf(tabDur to !untilMode, tabUntil to untilMode)) {
            x.setTextColor(if (sel) Color.WHITE else C_DARK)
            x.background = if (sel) rounded(C_PRIMARY, 16) else null
        }
        durBox.visibility = if (untilMode) View.GONE else View.VISIBLE
        untilBox.visibility = if (untilMode) View.VISIBLE else View.GONE
    }
    for (x in listOf(tabDur, tabUntil)) {
        x.textSize = 14f
        x.gravity = Gravity.CENTER
        tabs.addView(x, LinearLayout.LayoutParams(dp(110), dp(34)))
    }
    tabDur.setOnClickListener { untilMode = false; styleTabs(); refresh() }
    tabUntil.setOnClickListener { untilMode = true; styleTabs(); refresh() }
    val tLp = LinearLayout.LayoutParams(WRAP, WRAP)
    tLp.topMargin = dp(10)
    root.addView(tabs, tLp)
    root.addView(durBox, LinearLayout.LayoutParams(WRAP, WRAP))
    root.addView(untilBox, LinearLayout.LayoutParams(WRAP, WRAP))
    styleTabs()

    val hint = summary
    hint.textSize = 13f
    hint.setTextColor(C_DIMTXT)
    hint.gravity = Gravity.CENTER
    val hLp = LinearLayout.LayoutParams(WRAP, WRAP)
    hLp.topMargin = dp(8)
    root.addView(hint, hLp)

    // Chhoti screen par popup kate nahi, isliye scroll
    val scroll = ScrollView(this)
    scroll.addView(root)
    val dlg = AlertDialog.Builder(this).setView(scroll).create()

    // Recent: ek tap mein set
    val saved = recents()
    if (saved.isNotEmpty()) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        for (item in saved) {
            val n = item.drop(2).toIntOrNull() ?: continue
            val isUntil = item.startsWith("u:")
            val ch = TextView(this)
            ch.text = if (isUntil) "Until " + clock12(n) else dur(n)
            ch.textSize = 13f
            ch.setTextColor(C_DARK)
            ch.gravity = Gravity.CENTER
            ch.setPadding(dp(12), dp(7), dp(12), dp(7))
            val bg = rounded(Color.TRANSPARENT, 16)
            bg.setStroke(dp(1), C_LINE)
            ch.background = bg
            ch.setOnClickListener {
                untilAt = if (isUntil) nextAt(n) else 0L
                durMin = if (isUntil) minsTo(untilAt) else n
                confirmed = true
                addRecent(item)
                refreshDur(false)
                updateLeft()
                dlg.dismiss()
            }
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.leftMargin = dp(4)
            lp.rightMargin = dp(4)
            row.addView(ch, lp)
        }
        val rLp = LinearLayout.LayoutParams(WRAP, WRAP)
        rLp.topMargin = dp(10)
        root.addView(row, 1, rLp)
    }

    val btns = LinearLayout(this)
    btns.orientation = LinearLayout.HORIZONTAL
    btns.gravity = Gravity.CENTER
    val cancel = TextView(this)
    cancel.text = "Cancel"
    cancel.textSize = 15f
    cancel.setTextColor(C_DARK)
    cancel.gravity = Gravity.CENTER
    cancel.background = rounded(C_TILE, 24)
    cancel.setOnClickListener { dlg.dismiss() }
    ok.text = "Set"
    ok.textSize = 15f
    ok.typeface = Typeface.create("sans-serif", Typeface.BOLD)
    ok.setTextColor(Color.WHITE)
    ok.gravity = Gravity.CENTER
    ok.background = rounded(C_PRIMARY, 24)
    ok.setOnClickListener {
        val t = if (untilMode) minsTo(nextAt(untilMin())) else total()
        if (t in 1..1440) {
            refresh()
            addRecent(if (untilMode) "u:${untilMin()}" else "d:$t")
            confirmed = true
            dlg.dismiss()
        } else {
            toast("Pick between 1 minute and 24 hours")
        }
    }
    val b1 = LinearLayout.LayoutParams(dp(110), dp(48))
    b1.rightMargin = dp(8)
    btns.addView(cancel, b1)
    btns.addView(ok, LinearLayout.LayoutParams(dp(130), dp(48)))
    val bLp = LinearLayout.LayoutParams(WRAP, WRAP)
    bLp.topMargin = dp(14)
    root.addView(btns, bLp)

    // cancel / tap outside => put the old duration back
    dlg.setOnDismissListener {
        if (!confirmed && (durMin != origDur || untilAt != origUntil)) {
            untilAt = origUntil
            durMin = origDur
            refreshDur(false)
            updateLeft()
        }
    }

    refresh()
    dlg.window?.let { w ->
        w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        // keep the page behind visible so the live update can be seen
        w.setDimAmount(0.12f)
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (land) {
            w.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
            val lp = w.attributes
            lp.x = dp(80)
            w.attributes = lp
        } else {
            w.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            val lp = w.attributes
            lp.y = dp(24)
            w.attributes = lp
        }
    }
    dlg.show()
}
