package com.focuslock.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Rect
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Calendar

object Store {
    private fun p(c: Context) = c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    // ---------- Bags (3 app lists) ----------
    // Abhi sirf Bag 1 chalta hai (max 4 apps). Bag 2 aur 3 locked hain, future me padhai ke apps ke liye.
    const val MAX_BAG_APPS = 4
    const val UNLOCKED_BAGS = 1
    fun activeBag(c: Context) = 0
    fun setActiveBag(c: Context, i: Int) { p(c).edit().putInt("bag_active", 0).apply() }
    private fun bagKey(i: Int) = if (i == 0) "sel" else "sel$i"
    fun bag(c: Context, i: Int): Set<String> {
        val all = HashSet(p(c).getStringSet(bagKey(i), emptySet()) ?: emptySet())
        return if (i == 0) all.toList().sorted().take(MAX_BAG_APPS).toSet() else all
    }
    fun setBag(c: Context, i: Int, s: Set<String>) {
        val v = if (i == 0) s.toList().sorted().take(MAX_BAG_APPS).toSet() else s
        p(c).edit().putStringSet(bagKey(i), HashSet(v)).apply()
    }
    fun selected(c: Context): Set<String> = bag(c, activeBag(c))

    // ---------- Detox (sirf Shorts / Reels band, baaki sab chalega) ----------
    fun detoxShorts(c: Context) = p(c).getBoolean("dx_shorts", false)
    fun setDetoxShorts(c: Context, v: Boolean) { p(c).edit().putBoolean("dx_shorts", v).apply() }
    fun detoxReels(c: Context) = p(c).getBoolean("dx_reels", false)
    fun setDetoxReels(c: Context, v: Boolean) { p(c).edit().putBoolean("dx_reels", v).apply() }

    // ---------- Sound tile: music apps (Spotify / YT Music ...) ----------
    fun soundApps(c: Context): List<String> =
        (p(c).getString("snd_apps", "") ?: "").split(",").filter { it.isNotBlank() }
    fun addSoundApp(c: Context, pkg: String) {
        val l = soundApps(c)
        if (pkg !in l) p(c).edit().putString("snd_apps", (l + pkg).joinToString(",")).apply()
    }
    fun removeSoundApp(c: Context, pkg: String) {
        p(c).edit().putString("snd_apps", (soundApps(c) - pkg).joinToString(",")).apply()
    }
    fun sndIdx(c: Context) = p(c).getInt("snd_idx", 0)
    fun setSndIdx(c: Context, v: Int) { p(c).edit().putInt("snd_idx", v).apply() }

    // ---------- Manual stopwatch (black screen, top right) ----------
    fun swRunning(c: Context) = p(c).getLong("sw_start", 0L) > 0L
    fun swElapsed(c: Context): Long {
        val st = p(c).getLong("sw_start", 0L)
        val base = p(c).getLong("sw_base", 0L)
        return if (st > 0L) base + (System.currentTimeMillis() - st).coerceAtLeast(0L) else base
    }
    fun swToggle(c: Context) {
        val e = swElapsed(c)
        if (swRunning(c)) {
            p(c).edit().putLong("sw_base", e).putLong("sw_start", 0L).apply()
        } else {
            p(c).edit().putLong("sw_base", e).putLong("sw_start", System.currentTimeMillis()).apply()
        }
    }
    fun swReset(c: Context) { p(c).edit().putLong("sw_base", 0L).putLong("sw_start", 0L).apply() }

    fun detoxApps(c: Context): Set<String> = HashSet(p(c).getStringSet("dx_apps", emptySet()) ?: emptySet())
    fun detoxAppsOn(c: Context): Set<String> = HashSet(p(c).getStringSet("dx_apps_on", emptySet()) ?: emptySet())
    fun addDetoxApp(c: Context, pkg: String) {
        p(c).edit().putStringSet("dx_apps", detoxApps(c) + pkg).putStringSet("dx_apps_on", detoxAppsOn(c) + pkg).apply()
    }
    fun removeDetoxApp(c: Context, pkg: String) {
        p(c).edit().putStringSet("dx_apps", detoxApps(c) - pkg).putStringSet("dx_apps_on", detoxAppsOn(c) - pkg)
            .putStringSet("dx_full", detoxFull(c) - pkg).apply()
    }
    fun detoxFull(c: Context): Set<String> = HashSet(p(c).getStringSet("dx_full", emptySet()) ?: emptySet())
    fun setDetoxFull(c: Context, pkg: String, v: Boolean) {
        p(c).edit().putStringSet("dx_full", if (v) detoxFull(c) + pkg else detoxFull(c) - pkg).apply()
    }
    // Debug capture: kisi app ke visible view IDs 20 sec tak save karo
    fun dxDbgStart(c: Context, pkg: String) {
        p(c).edit().putString("dx_dbg_pkg", pkg).putLong("dx_dbg_until", System.currentTimeMillis() + 20000L)
            .putStringSet("dx_dbg_ids", HashSet()).apply()
    }
    fun dxDbgPkg(c: Context): String = p(c).getString("dx_dbg_pkg", "") ?: ""
    fun dxDbgUntil(c: Context): Long = p(c).getLong("dx_dbg_until", 0L)
    fun dxDbgIds(c: Context): List<String> = (p(c).getStringSet("dx_dbg_ids", emptySet()) ?: emptySet()).toList().sorted()
    fun dxDbgSave(c: Context, ids: Set<String>) { p(c).edit().putStringSet("dx_dbg_ids", HashSet(ids)).apply() }

    fun setDetoxAppOn(c: Context, pkg: String, v: Boolean) {
        p(c).edit().putStringSet("dx_apps_on", if (v) detoxAppsOn(c) + pkg else detoxAppsOn(c) - pkg).apply()
    }

    // ---------- Profile ----------
    fun profileName(c: Context): String = p(c).getString("profile_name", "") ?: ""
    fun setProfileName(c: Context, v: String) { p(c).edit().putString("profile_name", v.trim()).apply() }

    // ---------- Mode ----------
    fun allowMode(c: Context) = p(c).getBoolean("allow", true)
    fun setAllowMode(c: Context, v: Boolean) { p(c).edit().putBoolean("allow", v).apply() }
    fun strict(c: Context) = p(c).getBoolean("strict", false)
    fun setStrict(c: Context, v: Boolean) { p(c).edit().putBoolean("strict", v).apply() }

    // ---------- Session ----------
    fun until(c: Context): Long = p(c).getLong("until", 0L)
    fun sessionMinutes(c: Context) = p(c).getInt("sess_min", 0)
    fun startSession(c: Context, minutes: Long) {
        // Pichla session poora hua tha to uska reward pehle de do
        Limits.settleReward(c)
        // Pichla session poora hua tha to Study First unlock ginti me le lo
        Schedule.settle(c)
        p(c).edit()
            .putLong("until", System.currentTimeMillis() + minutes * 60_000L)
            .putInt("sess_min", minutes.toInt())
            .apply()
        addMinutes(c, minutes)
        addSession(c)
    }
    fun stopSession(c: Context) {
        // Timer poora ho chuka ho to reward milega, beech me exit kiya to nahi
        Limits.settleReward(c)
        // Timer poora ho chuka ho to Study First aaj ke liye unlock, beech me exit kiya to nahi
        Schedule.settle(c)
        p(c).edit().putLong("until", 0L).apply()
    }

    // +15 hold: session ko lamba karta hai (max 24 ghante)
    fun extendSession(c: Context, minutes: Long) {
        val now = System.currentTimeMillis()
        val u = until(c)
        if (now >= u) return
        val cap = now + 1440L * 60_000L
        val nu = minOf(u + minutes * 60_000L, cap)
        val added = (nu - u) / 60_000L
        if (added <= 0L) return
        p(c).edit()
            .putLong("until", nu)
            .putInt("sess_min", sessionMinutes(c) + added.toInt())
            .apply()
        addMinutes(c, added)
    }

    // Parachute: roz 1 milta hai (strict session se emergency exit)
    fun chutes(c: Context): Int {
        val cal = Calendar.getInstance()
        val today = (cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)).toString()
        if (p(c).getString("chute_day", "") != today) {
            p(c).edit().putString("chute_day", today).putInt("chutes", 1).apply()
        }
        return p(c).getInt("chutes", 1)
    }
    fun useChute(c: Context): Boolean {
        val n = chutes(c)
        if (n <= 0) return false
        p(c).edit().putInt("chutes", n - 1).apply()
        return true
    }
    fun sessionOn(c: Context) = System.currentTimeMillis() < until(c)

    // ---------- Routines (3) ----------
    fun rtDays(c: Context, r: Int) = p(c).getInt("rt${r}_days", 127)
    fun setRtDays(c: Context, r: Int, v: Int) { p(c).edit().putInt("rt${r}_days", v).apply() }
    fun rtStart(c: Context, r: Int) = p(c).getInt("rt${r}_start", 18 * 60)
    fun rtEnd(c: Context, r: Int) = p(c).getInt("rt${r}_end", 22 * 60)
    fun setRtStart(c: Context, r: Int, v: Int) { p(c).edit().putInt("rt${r}_start", v).apply() }
    fun setRtEnd(c: Context, r: Int, v: Int) { p(c).edit().putInt("rt${r}_end", v).apply() }
    fun rtOn(c: Context, r: Int) = p(c).getBoolean("rt${r}_on", false)
    fun setRtOn(c: Context, r: Int, v: Boolean) { p(c).edit().putBoolean("rt${r}_on", v).apply() }

    // Purane routines hata diye gaye: ab Schedule.kt mein Study First aur Sleep Lock hain
    fun inSchedule(c: Context): Boolean = false

    // ---------- Stats ----------
    private fun dayKey(y: Int, m: Int, d: Int) = String.format("min_%04d%02d%02d", y, m + 1, d)
    fun addMinutes(c: Context, minutes: Long) {
        val cal = Calendar.getInstance()
        val k = dayKey(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        p(c).edit().putLong(k, p(c).getLong(k, 0L) + minutes).apply()
    }
    fun dayMinutes(c: Context, y: Int, m: Int, d: Int): Long = p(c).getLong(dayKey(y, m, d), 0L)

    // Din ki kitni sessions start hui (stats ke liye)
    private fun sesKey(y: Int, m: Int, d: Int) = String.format("ses_%04d%02d%02d", y, m + 1, d)
    fun addSession(c: Context) {
        val cal = Calendar.getInstance()
        val k = sesKey(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
        p(c).edit().putInt(k, p(c).getInt(k, 0) + 1).apply()
    }
    fun daySessions(c: Context, y: Int, m: Int, d: Int): Int = p(c).getInt(sesKey(y, m, d), 0)

    fun active(c: Context) = sessionOn(c) || inSchedule(c)
}

/** Chhoti si "Settings thodi der ke liye khol do" pass (Notification access on karne ke liye). */
object Pass {
    @Volatile
    var settingsUntil = 0L
    /** Last time the Notification-access list itself was seen; its confirm dialog opens right after, so allow it briefly. */
    @Volatile
    var notifSeenAt = 0L
}

class BlockService : AccessibilityService() {
    private var lastAt = 0L
    private var homeAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    // Phone / emergency apps hamesha chalenge
    private val alwaysOk = setOf(
        "com.android.systemui", "android", "com.android.phone",
        "com.android.dialer", "com.google.android.dialer", "com.android.emergency",
        "com.android.server.telecom", "com.android.incallui",
        "com.samsung.android.dialer", "com.samsung.android.incallui",
        "com.samsung.android.app.telephonyui",
        "com.android.contacts", "com.google.android.contacts",
        // Samsung screenshot / smart select toolbar
        "com.samsung.android.app.smartcapture"
    )

    // Dialer aur Camera (sirf phone ke system apps) hamesha chalenge
    private val emergency: Set<String> by lazy {
        val out = HashSet<String>()
        val intents = listOf(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:")),
            Intent(Intent.ACTION_CALL_BUTTON),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        for (intent in intents) {
            try {
                for (r in packageManager.queryIntentActivities(intent, 0)) {
                    val f = r.activityInfo.applicationInfo.flags
                    val sys = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                    if ((f and sys) != 0) out.add(r.activityInfo.packageName)
                }
            } catch (e: Exception) {
            }
        }
        out
    }

    // PDF viewer apps (Drive se PDF kholne par alag viewer khulta hai).
    // Ye sirf tab chalenge jab pichla allowed app (jaise Drive) se khule, seedha nahi.
    private val pdfViewers: Set<String> by lazy {
        val out = HashSet<String>(
            listOf(
                "com.google.android.apps.docs",
                "com.google.android.apps.viewer",
                "com.google.android.apps.pdfviewer",
                "com.google.android.documentsui",
                "com.android.documentsui",
                "com.google.android.apps.nbu.files",
                "com.sec.android.app.myfiles",
                "com.samsung.android.app.notes",
                "com.adobe.reader",
                "cn.wps.moffice_eng"
            )
        )
        try {
            // Browsers ko alag rakho, taaki ye browser ka rasta na ban jaye
            val web = HashSet<String>()
            for (r in packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0)) {
                web.add(r.activityInfo.packageName)
            }
            val pdf = Intent(Intent.ACTION_VIEW)
            pdf.setDataAndType(Uri.parse("content://com.focuslock.app/x.pdf"), "application/pdf")
            for (r in packageManager.queryIntentActivities(pdf, 0)) {
                val n = r.activityInfo.packageName
                if (n !in web) out.add(n)
            }
        } catch (e: Exception) {
        }
        out
    }

    // Pichla allowed app jo samne tha (PDF viewer ka rasta check karne ke liye)
    private var lastOkPkg = ""

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val pkg = e?.packageName?.toString() ?: return
        checkDetox(pkg)
        checkLimit(pkg)
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg == packageName || pkg in alwaysOk) return
        if (pkg in emergency) return
        if (checkSchedule(pkg)) return
        if (!Store.active(this)) return
        // Session chal raha ho aur home screen aaye to wapas black focus screen pe bhej do
        if (pkg == homePkg()) {
            val t = System.currentTimeMillis()
            if (Store.sessionOn(this) && t - homeAt > 800L) {
                homeAt = t
                val hcls = e.className?.toString() ?: ""
                // Launcher ka event kabhi kabhi bina home dabaye bhi aata hai (PDF/popup khulte time).
                // Thodi der baad dekho: sach me home upar ho tabhi focus screen pe bhejo.
                handler.postDelayed({
                    val cur = try { rootInActiveWindow?.packageName?.toString() } catch (x: Exception) { null }
                    if (cur == null || cur == pkg) {
                        lastOkPkg = ""
                        if (Store.sessionOn(this)) {
                            dbgNotify("HOME " + pkg, hcls)
                            openFocus()
                        }
                    }
                }, 400L)
            }
            return
        }
        if (pkg == imePkg()) return

        // Notification-access screen ko session me thodi der ke liye khulne do (strict me nahi)
        // Strict me bhi sirf "Notification access" wali screen khulegi, baaki Settings band
        val nowMs = System.currentTimeMillis()
        if (nowMs < Pass.settingsUntil) {
            val isSettings = pkg == "com.android.settings" || pkg.startsWith("com.samsung.android.settings") ||
                pkg.contains("permissioncontroller")
            if (isSettings) {
                val cls = e.className?.toString() ?: ""
                val onNotifScreen = cls.contains("NotificationAccess") || cls.contains("NotificationListener")
                if (onNotifScreen) Pass.notifSeenAt = nowMs
                // The "Allow FocusLock?" confirm dialog has its own window/class, so also allow
                // anything from Settings for a short while after the Notification-access list was seen.
                if (!Store.strict(this) || onNotifScreen || nowMs - Pass.notifSeenAt < 20_000L) return
            }
        }

        val sel = Store.selected(this)
        var block = if (Store.allowMode(this)) pkg !in sel else pkg in sel
        if (Store.strict(this) && pkg == "com.android.settings") block = true
        // Sound tile me jo music apps add kiye hain wo session me chalne do
        if (pkg in Store.soundApps(this)) block = false
        // PDF viewer: Drive jaise allowed app se khula ho (ya viewer already khula ho) to chalne do
        val cls = e.className?.toString() ?: ""
        if (block && Store.allowMode(this) && (pkg in pdfViewers || cls.lowercase().contains("pdf")) &&
            (lastOkPkg == pkg || (lastOkPkg.isNotEmpty() && lastOkPkg in sel))) {
            block = false
        }
        if (!block) {
            lastOkPkg = pkg
            return
        }

        // Allowed app (jaise PDF viewer) ke upar chhoti window aaye (jaise "Ask Gemini" chip)
        // to wo overlay hai, naya app nahi: ignore karo (asli apps poori screen ke hote hain)
        if (lastOkPkg.isNotEmpty()) {
            val small = try {
                val r = Rect()
                e.source?.getBoundsInScreen(r)
                val dm = resources.displayMetrics
                !r.isEmpty && r.width().toLong() * r.height() < dm.widthPixels.toLong() * dm.heightPixels * 0.4
            } catch (x: Exception) {
                false
            }
            if (small) return
        }

        // Screen asli me badli ya nahi, thodi der baad dekho: wahi allowed app upar hai to block mat karo.
        val from = lastOkPkg
        if (from.isNotEmpty()) {
            handler.postDelayed({
                val cur = try { rootInActiveWindow?.packageName?.toString() } catch (x: Exception) { null }
                if (cur != null && cur == from) return@postDelayed
                if (lastOkPkg == from) lastOkPkg = ""
                blockNow(pkg, cls)
            }, 400L)
            return
        }
        blockNow(pkg, cls)
    }

    // Abhi test ke liye: block hone par ek notification me app ka package + screen ka naam (screenshot le lena)
    private fun dbgNotify(pkg: String, cls: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.createNotificationChannel(
                android.app.NotificationChannel("fl_dbg", "Block debug", android.app.NotificationManager.IMPORTANCE_DEFAULT)
            )
            val b = android.app.Notification.Builder(this, "fl_dbg")
            b.setSmallIcon(android.R.drawable.ic_dialog_info)
            b.setContentTitle("Blocked: $pkg")
            b.setContentText(cls)
            b.setStyle(android.app.Notification.BigTextStyle().bigText(pkg + "\n" + cls))
            nm.notify(9911, b.build())
        } catch (x: Exception) {
        }
    }

    // Blocked app ko hatao aur focus screen / home pe bhejo
    private fun blockNow(pkg: String, cls: String) {
        if (!Store.active(this)) return
        val now = System.currentTimeMillis()
        if (now - lastAt < 600) return
        lastAt = now
        dbgNotify(pkg, cls)
        // Abhi test ke liye: toast me blocked app ka package naam bhi dikhta hai
        Toast.makeText(this, "Focus mode ON\n$pkg", Toast.LENGTH_LONG).show()
        if (Store.sessionOn(this)) {
            // Seedha focus screen pe lao (home screen ki jhalak nahi). Na aaye to purana tareeka.
            openFocus()
            handler.postDelayed({
                val cur = try { rootInActiveWindow?.packageName?.toString() } catch (e: Exception) { null }
                if (cur != null && cur != packageName && Store.sessionOn(this)) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    handler.postDelayed({ if (Store.sessionOn(this)) openFocus() }, 250L)
                }
            }, 450L)
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    // ---------- Schedule: Study First aur Sleep Lock ----------
    private var schAt = 0L

    private fun checkSchedule(pkg: String): Boolean {
        if (!Schedule.anyOn(this) || pkg == homePkg() || pkg == imePkg()) return false
        val msg = Schedule.blockMessage(this, pkg) ?: return false
        val now = SystemClock.uptimeMillis()
        if (now - schAt > 800L) {
            schAt = now
            showLocked(msg)
        }
        return true
    }

    // Locked app khulte hi chhoti si "Locked" screen dikhao (na aaye to purana tareeka: Home + toast)
    private fun showLocked(msg: String) {
        try {
            val i = Intent(this, LockedActivity::class.java)
            i.putExtra("msg", msg)
            i.putExtra("sleep", msg.startsWith("Sleep"))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(i)
        } catch (e: Exception) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    // App pehle se khula ho aur sleep time shuru ho jaye, isliye har 20 sec check
    private val schPoll = object : Runnable {
        override fun run() {
            val cur = try { rootInActiveWindow?.packageName?.toString() } catch (e: Exception) { null }
            if (cur != null && Schedule.sleepingNow(this@BlockService) &&
                cur != packageName && cur !in alwaysOk && cur !in emergency) {
                checkSchedule(cur)
            }
            handler.postDelayed(this, 20_000L)
        }
    }

    // ---------- App limits: roz ki time limit poori hote hi app band ----------
    private var limAt = 0L
    private var limLastPkg = ""
    private var limPkg = ""
    private var limSet: Set<String> = emptySet()
    private var limSetAt = 0L
    private val limPoll = object : Runnable {
        override fun run() {
            val cur = try { rootInActiveWindow?.packageName?.toString() } catch (e: Exception) { null }
            if (cur != null && cur == limPkg) {
                if (enforceLimit(cur)) {
                    limPkg = ""
                } else {
                    handler.postDelayed(this, 20_000L)
                }
            } else {
                limPkg = ""
            }
        }
    }

    private fun checkLimit(pkg: String) {
        if (pkg == packageName || pkg in alwaysOk) return
        val now = SystemClock.uptimeMillis()
        if (now - limSetAt > 1500L) {
            limSetAt = now
            limSet = Limits.pkgs(this)
        }
        if (pkg !in limSet) return
        if (pkg == limLastPkg && now - limAt < 2000L) return
        limLastPkg = pkg
        limAt = now
        if (enforceLimit(pkg)) return
        // App khula hai: har 20 sec baad dobara check (limit beech me poori ho sakti hai)
        if (limPkg != pkg) {
            limPkg = pkg
            handler.removeCallbacks(limPoll)
            handler.postDelayed(limPoll, 20_000L)
        }
    }

    private fun enforceLimit(pkg: String): Boolean {
        if (!Limits.reached(this, pkg)) return false
        performGlobalAction(GLOBAL_ACTION_HOME)
        Toast.makeText(this, "Daily limit reached", Toast.LENGTH_SHORT).show()
        return true
    }

    // ---------- Detox: YouTube Shorts / Instagram Reels ----------
    private var dxAt = 0L
    private var dxLastHit = 0L
    private var dxHits = 0
    private val ytIds = listOf(
        "reel_recycler", "reel_player_page_container", "reel_watch_fragment_root", "shorts_player_page_container"
    )
    private val igIds = listOf(
        "clips_viewer_view_pager", "clips_viewer_container", "clips_swipe_refresh_container",
        "root_clips_layout", "clips_video_container"
    )

    private var igSeenAt = 0L
    private var dxPolling = false
    // Snapchat jaise apps me events kam aate hain, isliye app khula rahe to har ~0.8 sec screen khud check karo
    private val dxPoll = object : Runnable {
        override fun run() {
            val root = rootInActiveWindow
            val p = root?.packageName?.toString()
            if (root != null && p != null && p in dxApps && p !in dxFull) {
                if (scanGeneric(root, false)) hitAction("Reels blocked")
                handler.postDelayed(this, 800L)
            } else {
                dxPolling = false
            }
        }
    }

    private var dxApps: Set<String> = emptySet()
    private var dxFull: Set<String> = emptySet()
    private var dbgPkg = ""
    private var dbgUntil = 0L
    private var lastDbgUntil = 0L
    private val dbgIds = HashSet<String>()
    private var dxCacheAt = 0L
    private var dxAppAt = 0L
    private val genericKeys = listOf("reel", "spotlight", "shorts", "short_video", "clips_viewer")
    // Chat / DM screen ke ids: inme hum Reels-block nahi karte (chat khulne do)
    // sirf DM thread ke andar wale ids (nav bar ke ids jaise ngs_chat_icon_container ya direct_tab NAHI)
    private val chatKeys = listOf(
        "thread_composer", "message_composer", "direct_thread", "direct_text_message", "row_thread",
        "inbox_refreshable", "row_inbox", "thread_list"
    )

    /** Chat/DM screen khuli hai? (view ID ke naam se) */
    private fun inChat(root: AccessibilityNodeInfo): Boolean {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var n = 0
        while (q.isNotEmpty() && n < 800) {
            val node = q.removeFirst()
            n++
            val id = node.viewIdResourceName
            if (id != null && node.isVisibleToUser) {
                val low = id.lowercase()
                if (chatKeys.any { low.contains(it) }) return true
            }
            for (i in 0 until node.childCount) {
                val ch = node.getChild(i)
                if (ch != null) q.add(ch)
            }
        }
        return false
    }

    private fun hitAction(msg: String) {
        val now = SystemClock.uptimeMillis()
        if (now - dxLastHit < 2500L) dxHits++ else dxHits = 1
        dxLastHit = now
        if (dxHits >= 3) {
            dxHits = 0
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /** Node ya uske 2 level neeche ke bacchon me koi selected hai? (Snapchat nav tab ke liye) */
    private fun selectedDeep(node: AccessibilityNodeInfo, depth: Int): Boolean {
        if (node.isSelected || node.isChecked) return true
        if (depth <= 0) return false
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            if (selectedDeep(ch, depth - 1)) return true
        }
        return false
    }

    /** Kisi bhi app me Reels/Spotlight jaisi screen dhoondho (view ID ke naam se). */
    private fun scanGeneric(root: AccessibilityNodeInfo, capture: Boolean): Boolean {
        var hit = false
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var n = 0
        while (q.isNotEmpty() && n < 800) {
            val node = q.removeFirst()
            n++
            val id = node.viewIdResourceName
            if (id != null && node.isVisibleToUser) {
                if (capture && dbgIds.size < 400) dbgIds.add(id + (if (node.isClickable) " [click]" else "") + (if (node.isSelected) " [sel]" else ""))
                // Snapchat: bottom bar me Spotlight tab selected ho to Spotlight khuli hai
                if (!hit && id.endsWith("ngs_spotlight_icon_container") && selectedDeep(node, 2)) hit = true
                // Snapchat: Spotlight video ka "favorite" (heart) button sirf Spotlight pe dikhta hai
                if (!hit && id == "com.snapchat.android:id/favorite") hit = true
                if (!hit && !node.isClickable) {
                    val low = id.lowercase()
                    if (genericKeys.any { low.contains(it) }) hit = true
                }
            }
            if (capture && dbgIds.size < 400 && node.isVisibleToUser) {
                val d = (node.contentDescription?.toString() ?: node.text?.toString() ?: "").trim()
                if (d.isNotEmpty()) dbgIds.add("txt:" + d.take(40) + (if (node.isSelected) " [sel]" else ""))
            }
            // Fallback: jin apps me view ID nahi hote (Snapchat), selected tab ka naam dekho
            if (!hit && node.isSelected && node.isVisibleToUser) {
                val label = ((node.contentDescription?.toString() ?: "") + " " + (node.text?.toString() ?: "")).lowercase()
                if (label.contains("spotlight") || label.contains("reels") || label.contains("shorts")) hit = true
            }
            for (i in 0 until node.childCount) {
                val ch = node.getChild(i)
                if (ch != null) q.add(ch)
            }
        }
        return hit
    }

    private fun checkDetox(pkg: String) {
        if (pkg == packageName) return
        val t0 = SystemClock.uptimeMillis()
        if (t0 - dxCacheAt > 1500L) {
            dxCacheAt = t0
            dxApps = Store.detoxAppsOn(this)
            dxFull = Store.detoxFull(this)
            dbgPkg = Store.dxDbgPkg(this)
            dbgUntil = Store.dxDbgUntil(this)
            if (dbgUntil != lastDbgUntil) {
                lastDbgUntil = dbgUntil
                dbgIds.clear()
            }
        }
        val capture = pkg == dbgPkg && System.currentTimeMillis() < dbgUntil
        if (pkg in dxApps && pkg in dxFull) {
            if (t0 - dxAppAt > 800L) {
                dxAppAt = t0
                performGlobalAction(GLOBAL_ACTION_HOME)
                Toast.makeText(this, "Blocked by Detox", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (pkg in dxApps && pkg !in dxFull && !dxPolling) {
            dxPolling = true
            handler.postDelayed(dxPoll, 800L)
        }
        if ((pkg in dxApps && pkg !in dxFull) || capture) {
            if (t0 - dxAt < 350L) return
            dxAt = t0
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != pkg) return
            val hit = scanGeneric(root, capture)
            if (capture) Store.dxDbgSave(this, dbgIds)
            if (hit && pkg in dxApps) hitAction("Reels blocked")
            return
        }
        val yt = pkg == "com.google.android.youtube"
        val ig = pkg == "com.instagram.android"
        if (!yt && !ig) return
        if (yt && !Store.detoxShorts(this)) return
        if (ig && !Store.detoxReels(this)) return
        val now = SystemClock.uptimeMillis()
        if (now - dxAt < 350L) return
        dxAt = now
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return
        if (ig) {
            handleInstagram(root, now)
            return
        }
        var hit = false
        for (n in if (yt) ytIds else igIds) {
            val l = root.findAccessibilityNodeInfosByViewId("$pkg:id/$n")
            if (l != null && l.any { it.isVisibleToUser }) {
                hit = true
                break
            }
        }
        if (!hit) {
            igSeenAt = 0L
            return
        }
        if (ig && inChat(root)) return
        if (ig) {
            // Chat khulte time Reels ka view thodi der dikhta hai: lagataar 2 baar dikhe tabhi block karo
            if (igSeenAt == 0L || now - igSeenAt > 1500L) {
                igSeenAt = now
                handler.postDelayed({ checkDetox(pkg) }, 450L)
                return
            }
            if (now - igSeenAt < 300L) return
            igSeenAt = 0L
        }
        if (now - dxLastHit < 2500L) dxHits++ else dxHits = 1
        dxLastHit = now
        if (dxHits >= 3) {
            dxHits = 0
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        Toast.makeText(this, if (yt) "Shorts blocked" else "Reels blocked", Toast.LENGTH_SHORT).show()
    }

    // ---------- Instagram Reels (safe version: BACK spam nahi, galat page nahi khulega) ----------
    private fun igNodes(root: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> =
        root.findAccessibilityNodeInfosByViewId("com.instagram.android:id/$id") ?: emptyList()

    private fun clickUp(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var d = 0
        while (x != null && d < 4) {
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            x = x.parent
            d++
        }
        return false
    }

    private fun clickByDesc(root: AccessibilityNodeInfo, names: List<String>): Boolean {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var cnt = 0
        while (q.isNotEmpty() && cnt < 600) {
            val node = q.removeFirst()
            cnt++
            val d = node.contentDescription?.toString()?.trim()?.lowercase()
            if (d != null && node.isVisibleToUser && d in names) {
                if (clickUp(node)) return true
            }
            for (i in 0 until node.childCount) {
                val ch = node.getChild(i)
                if (ch != null) q.add(ch)
            }
        }
        return false
    }

    /** Bottom bar / side rail ka Home tab dabao (Instagram ka apna navigation, back-stack nahi chhedta). */
    private fun clickIgHome(root: AccessibilityNodeInfo): Boolean {
        for (n in igNodes(root, "feed_tab")) if (clickUp(n)) return true
        return clickByDesc(root, listOf("home"))
    }

    /** Debug: block hone ke waqt screen pe kya tha, wo list save karo (Detox > Instagram card long-press > Show captured IDs). */
    private fun saveHitSnapshot(root: AccessibilityNodeInfo, reelsTab: Boolean, viewer: Boolean) {
        val out = HashSet<String>()
        out.add("HIT reelsTab=$reelsTab viewer=$viewer")
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var n = 0
        while (q.isNotEmpty() && n < 500 && out.size < 150) {
            val node = q.removeFirst()
            n++
            if (node.isVisibleToUser) {
                val id = node.viewIdResourceName
                val flags = (if (node.isClickable) " [click]" else "") + (if (node.isSelected) " [sel]" else "")
                if (id != null) out.add(id.removePrefix("com.instagram.android:id/") + flags)
                val d = node.contentDescription?.toString()?.trim()
                if (!d.isNullOrEmpty() && (node.isSelected || node.isClickable)) out.add("desc:" + d.take(30) + flags)
            }
            for (i in 0 until node.childCount) {
                val ch = node.getChild(i)
                if (ch != null) q.add(ch)
            }
        }
        Store.dxDbgSave(this, out)
    }

    private fun handleInstagram(root: AccessibilityNodeInfo, now: Long) {
        val dm = resources.displayMetrics
        // 1) Reels tab selected hai?
        val reelsTab = igNodes(root, "clips_tab").any { it.isSelected || it.isChecked || it.parent?.isSelected == true }
        // 2) Poori screen wala Reels viewer (chhote/preload containers nahi)
        var viewer = false
        for (n in igNodes(root, "clips_viewer_view_pager")) {
            if (!n.isVisibleToUser) continue
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.width() >= dm.widthPixels * 0.5f && r.height() >= dm.heightPixels * 0.6f) {
                viewer = true
                break
            }
        }
        if (!reelsTab && !viewer) {
            igSeenAt = 0L
            return
        }
        if (inChat(root)) return
        // lagataar 2 baar dikhe tabhi action (page badalte time galti na ho)
        if (igSeenAt == 0L || now - igSeenAt > 1500L) {
            igSeenAt = now
            handler.postDelayed({ checkDetox("com.instagram.android") }, 450L)
            return
        }
        if (now - igSeenAt < 300L) return
        igSeenAt = 0L
        saveHitSnapshot(root, reelsTab, viewer)
        if (now - dxLastHit < 2500L) dxHits++ else dxHits = 1
        dxLastHit = now
        if (dxHits >= 3) {
            // 3 baar koshish ke baad bhi Reels: Instagram se bahar (BACK se history nahi chhedte)
            dxHits = 0
            performGlobalAction(GLOBAL_ACTION_HOME)
            Toast.makeText(this, "Reels blocked", Toast.LENGTH_SHORT).show()
            return
        }
        var done = false
        if (reelsTab) done = clickIgHome(root)
        if (!done && viewer) {
            done = clickByDesc(root, listOf("back", "close", "navigate up"))
            // fullscreen reel (tab nahi): sirf pehli koshish me ek BACK, jaise tum khud karte
            if (!done && dxHits == 1) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                done = true
            }
        }
        if (done) Toast.makeText(this, "Reels blocked", Toast.LENGTH_SHORT).show()
    }

    // Blocked app khulte hi black focus screen samne aaye
    private fun openFocus() {
        try {
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun homePkg(): String? {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }

    private fun imePkg(): String? {
        val id = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return id?.substringBefore('/')
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Notif.cancelSetup(this)
        handler.removeCallbacks(schPoll)
        handler.postDelayed(schPoll, 20_000L)
    }

    // User ne Accessibility band kar di: agar kuch enforce hona tha to reminder bhejo
    override fun onUnbind(intent: Intent?): Boolean {
        handler.removeCallbacks(schPoll)
        if (Store.sessionOn(this) || Store.detoxShorts(this) || Store.detoxReels(this) || Schedule.anyOn(this)) {
            Notif.showAccessibilityNeeded(this)
        }
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}
}
