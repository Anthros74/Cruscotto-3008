package it.antonio.cruscotto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.Typeface
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        var current: MainActivity? = null
        private const val ANZIO_LAT = 41.4475
        private const val ANZIO_LON = 12.6270
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var font: Typeface
    private var palette: Palette = M3.palette("terracotta", "Terracotta", 0xFFE0794F.toInt(), 0)
    private var themeAnim: android.animation.ValueAnimator? = null
    private var coverSeed: Int? = null
    private var coverKey: String? = null
    private val tileViews = ArrayList<Pair<View, TextView>>()
    /** For each tile: fixed family colours, or null = follows the cover palette (index in tileDyn). */
    private val tileFixed = ArrayList<Pair<Int, Int>?>()
    private val tileDyn = ArrayList<Int>()
    private lateinit var gearBtn: ImageButton
    private var glass = 1
    private val handler = Handler(Looper.getMainLooper())
    private val icons by lazy { IconProvider(this) }

    private lateinit var backdrop: BackdropView
    private lateinit var content: LinearLayout
    private lateinit var clockCard: FrameLayout
    private lateinit var clock: ClockView
    private lateinit var rev: TextView
    private lateinit var weatherView: WeatherView
    private lateinit var mediaCard: LinearLayout
    private lateinit var art: SquareImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var progress: WavyProgress
    private lateinit var prevBtn: ImageButton
    private lateinit var playBtn: ImageButton
    private lateinit var nextBtn: ImageButton
    private lateinit var strip: TileGrid

    private var weather: Weather? = null
    private var lastLoc: Location? = null
    private var weatherLoc: Location? = null
    private var weatherAt = 0L
    private var locListening = false

    /** While driving: new position every ~2 min, weather refreshed every 4 km or 10 minutes. */
    private val locListener = android.location.LocationListener { loc ->
        lastLoc = loc
        val far = weatherLoc?.let { loc.distanceTo(it) > 4000f } ?: true
        if (far || System.currentTimeMillis() - weatherAt > 10 * 60_000L) Thread { loadWeather() }.start()
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (locListening || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = getSystemService(LocationManager::class.java) ?: return
        val provider = when {
            android.os.Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> LocationManager.GPS_PROVIDER
        }
        try { lm.requestLocationUpdates(provider, 120_000L, 1000f, locListener, Looper.getMainLooper()); locListening = true } catch (e: Exception) { }
    }

    private fun stopLocation() {
        if (!locListening) return
        try { getSystemService(LocationManager::class.java)?.removeUpdates(locListener) } catch (e: Exception) { }
        locListening = false
    }
    private var controller: MediaController? = null
    private var sessionsListening = false

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        prefs = getSharedPreferences("cruscotto", MODE_PRIVATE)
        font = try {
            Typeface.Builder(assets, "fonts/fredoka.ttf").setFontVariationSettings("'wght' 600").build()
        } catch (e: Exception) { Typeface.DEFAULT_BOLD }
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        if (prefs.getBoolean("asked", false) && !prefs.getBoolean("askedContacts", false)) {
            prefs.edit().putBoolean("askedContacts", true).apply()
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 10)
        }
        if (!prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("askedContacts", true).apply()
            prefs.edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        hideBars()
        clock.face = prefs.getInt("face", 0)
        applyTheme()
        connectMedia()
        handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
        handler.removeCallbacks(progressLoop); handler.post(progressLoop)
        startLocation()
    }

    override fun onPause() {
        stopLocation()
        handler.removeCallbacks(weatherLoop)
        handler.removeCallbacks(progressLoop)
        super.onPause()
    }

    override fun onDestroy() {
        if (current === this) current = null
        // stop everything that could call back into a closed screen
        themeAnim?.removeAllListeners(); themeAnim?.cancel(); themeAnim = null
        handler.removeCallbacksAndMessages(null)
        stopLocation()
        try { controller?.unregisterCallback(mediaCallback) } catch (e: Exception) { }
        controller = null
        if (sessionsListening) {
            try { getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) { }
            sessionsListening = false
        }
        super.onDestroy()
    }

    private val alive get() = !isFinishing && !isDestroyed

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
        startLocation()
        buildStrip()
    }

    private fun hideBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---------- layout ----------

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun roundClip(v: View, radius: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(radius).toFloat())
            }
        }
        v.clipToOutline = true
    }

    private fun buildUi() {
        val gap = dp(8f)
        val root = FrameLayout(this)
        backdrop = BackdropView(this)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))

        content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        // same small margin on every side: the camera hole sits over the clock card's corner, which stays empty
        content.setPadding(gap, gap, gap, gap)

        // 1. clock
        clockCard = FrameLayout(this)
        clock = ClockView(this, font)
        clock.setOnClickListener {
            clock.face = clock.face + 1
            prefs.edit().putInt("face", clock.face).apply()
        }
        clock.setOnLongClickListener { openSettings(); true }
        clockCard.addView(clock, FrameLayout.LayoutParams(-1, -1))
        rev = TextView(this).apply {
            textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            val code = try { packageManager.getPackageInfo(packageName, 0).longVersionCode } catch (e: Exception) { 0L }
            text = "rev $code"
        }
        clockCard.addView(rev, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(16f), dp(14f), 0, 0) })
        gearBtn = ImageButton(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            contentDescription = "Impostazioni"
            setOnClickListener { openSettings() }
        }
        clockCard.addView(gearBtn, FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8f), dp(8f), 0) })
        // left column: clock above, music below, both square
        val leftCol = TileGrid(this, 1, 2, gap)
        leftCol.addView(clockCard)
        content.addView(leftCol, lp(-2, -1))

        // 2. weather
        weatherView = WeatherView(this, font)
        weatherView.setOnClickListener { weatherView.nextPage() }
        weatherView.setOnLongClickListener {
            handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
            Toast.makeText(this, "Aggiorno il meteo…", Toast.LENGTH_SHORT).show(); true
        }
        content.addView(weatherView, lp(0, -1, 1f).apply { leftMargin = gap })

        // 3. player: whole square cover, then title, progress, controls
        mediaCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(10f))
            setOnClickListener { openPlayerApp() }
        }
        // square card: cover on the left (whole, never cropped), title and artist beside it
        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        art = SquareImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        roundClip(art, 16f)
        art.setOnClickListener { openPlayerApp() }
        topRow.addView(art, lp(-2, -1))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        title = TextView(this).apply { textSize = 15f; typeface = font; maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        artist = TextView(this).apply { textSize = 12f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2f), 0, 0) }
        texts.addView(title); texts.addView(artist)
        topRow.addView(texts, lp(0, -1, 1f).apply { leftMargin = dp(10f) })
        mediaCard.addView(topRow, lp(-1, 0, 1f))
        progress = WavyProgress(this)
        mediaCard.addView(progress, lp(-1, dp(14f)).apply { topMargin = dp(6f) })
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        prevBtn = ImageButton(this); playBtn = ImageButton(this); nextBtn = ImageButton(this)
        for (b in listOf(prevBtn, playBtn, nextBtn)) { b.scaleType = ImageView.ScaleType.FIT_CENTER; b.setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) }
        prevBtn.setOnClickListener { controller?.transportControls?.skipToPrevious() }
        nextBtn.setOnClickListener { controller?.transportControls?.skipToNext() }
        playBtn.setOnClickListener { togglePlay() }
        ctl.addView(prevBtn, lp(dp(40f), dp(40f)))
        ctl.addView(View(this), lp(0, 1, 1f))
        ctl.addView(playBtn, lp(dp(50f), dp(50f)))
        ctl.addView(View(this), lp(0, 1, 1f))
        ctl.addView(nextBtn, lp(dp(40f), dp(40f)))
        mediaCard.addView(ctl, lp(-1, -2).apply { topMargin = dp(4f) })
        leftCol.addView(mediaCard)

        // 4. app strip: YouTube, Gemini and the family, each tile in its own colour
        strip = TileGrid(this, 2, SLOT_COUNT / 2, dp(7f))
        content.addView(strip, lp(-2, -1).apply { leftMargin = gap })

        setContentView(root)
    }

    /** The palette the dashboard should have now: from the cover when music plays, otherwise the base one. */
    private fun targetPalette(): Palette {
        val style = prefs.getInt("schemeStyle", 0)
        val seed = coverSeed
        return if (prefs.getString("colorSource", "cover") == "cover" && seed != null) M3.palette("cover", "Copertina", seed, style)
        else M3.base(this, prefs)
    }

    /** Re-reads settings and slides smoothly to the new colours. */
    private fun applyTheme(animate: Boolean = false) {
        glass = Glass.percent(prefs)
        backdrop.animated = prefs.getBoolean("bgAnim", true)
        val to = targetPalette()
        themeAnim?.cancel()
        if (!animate) { palette = to; applyColors(); buildStrip(); return }
        val from = palette
        themeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener { palette = M3.mix(from, to, it.animatedValue as Float); applyColors() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { palette = to; applyColors(); buildStrip() }
            })
            start()
        }
    }

    private fun applyColors() {
        val a = Glass.panelAlpha(glass)
        val pl = palette
        window.decorView.setBackgroundColor(pl.bg)
        backdrop.palette = pl
        clockCard.background = glassCard(pl.c1, a)
        clock.palette = pl
        rev.setTextColor(withAlpha(pl.onC1, 200))
        gearBtn.background = glassCard(pl.onC1, 36, 21f)
        gearBtn.setImageDrawable(Glyph(Glyph.SETTINGS, pl.onC1))
        weatherView.palette = pl
        weatherView.skyAlpha = Glass.skyAlpha(glass)
        roundClip(weatherView, 28f)
        mediaCard.background = glassCard(pl.c3, a)
        title.setTextColor(pl.onC3)
        artist.setTextColor(withAlpha(pl.onC3, 190))
        progress.active = pl.a2; progress.track = withAlpha(pl.onC3, 60); progress.invalidate()
        prevBtn.background = glassCard(pl.onC3, 30, 21f)
        nextBtn.background = glassCard(pl.onC3, 30, 21f)
        prevBtn.setImageDrawable(Glyph(Glyph.PREV, pl.onC3))
        nextBtn.setImageDrawable(Glyph(Glyph.NEXT, pl.onC3))
        for ((i, tv) in tileViews.withIndex()) {
            val (bg, on) = tileFixed.getOrNull(i) ?: pl.tile(tileDyn.getOrElse(i) { i })
            tv.first.background = glassCard(bg, a, 24f)
            tv.second.setTextColor(on)
        }
        updateMedia()
    }

    // ---------- app strip ----------

    private fun buildStrip() {
        strip.removeAllViews()
        tileViews.clear(); tileFixed.clear(); tileDyn.clear()
        var dyn = 0
        val style = IconStyle.from(prefs)
        val iconDp = when (style.size) { 0 -> 30f; 2 -> 44f; else -> 37f }
        val px = dp(iconDp)
        val slots = resolveSlots()
        val a = Glass.panelAlpha(glass)
        for ((i, value) in slots.withIndex()) {
            val isContact = value.startsWith("contact:") || value.startsWith("find:")
            val person = if (isContact) Contacts.load(this, value) else null
            val fixed = if (isContact) Contacts.fixedColors(person?.name ?: value.removePrefix("find:")) else null
            val dynIndex = if (fixed == null) dyn++ else -1
            tileFixed.add(fixed); tileDyn.add(dynIndex)
            val (bg, on) = fixed ?: palette.tile(dynIndex)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = glassCard(bg, a, 24f)
            }
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            val tv = TextView(this).apply {
                textSize = 11f; setTextColor(on); maxLines = 1; gravity = Gravity.CENTER
                ellipsize = TextUtils.TruncateAt.END
            }
            tileViews.add(tile to tv)
            var showLabel = style.labels
            when {
                isContact -> {
                    val fallback = value.removePrefix("find:").substringBefore(" ")
                    iv.setImageBitmap(Contacts.avatar(this, person, if (value.startsWith("find:")) fallback else "?", on, bg, px))
                    tv.text = person?.firstName ?: fallback
                    showLabel = true
                    tile.setOnClickListener { callPerson(person, value) }
                    tile.setOnLongClickListener { contactMenu(i, person, value); true }
                }
                value == GEMINI -> {
                    val pkg = geminiPackage()
                    val src = prefs.getString("ov:$pkg", null) ?: style.source
                    if (pkg != null) iv.setImageDrawable(icons.render(pkg, src, style, withAlpha(on, 40), on, px))
                    tv.text = "Gemini"
                    tile.setOnClickListener { openGemini() }
                    tile.setOnLongClickListener { slotMenu(i, pkg ?: GEMINI); true }
                }
                value.isNotEmpty() && packageManager.getLaunchIntentForPackage(value) != null -> {
                    val src = prefs.getString("ov:$value", null) ?: style.source
                    iv.setImageDrawable(icons.render(value, src, style, withAlpha(on, 40), on, px))
                    tv.text = icons.label(value)
                    tile.setOnClickListener { launch(value) }
                    tile.setOnLongClickListener { slotMenu(i, value); true }
                }
                else -> {
                    iv.setImageDrawable(Glyph(Glyph.PLUS, on))
                    iv.alpha = 0.8f
                    tv.text = "Aggiungi"
                    showLabel = true
                    tile.setOnClickListener { fillSlot(i) }
                }
            }
            tile.addView(iv, lp(px, px))
            if (showLabel) tile.addView(tv, lp(-1, -2).apply { setMargins(dp(4f), dp(4f), dp(4f), 0) })
            strip.addView(tile)
        }
    }

    /** Gemini app if installed, otherwise the Google app that hosts it on Samsung. */
    private fun geminiPackage(): String? = listOf("com.google.android.apps.bard", "com.google.android.googlequicksearchbox")
        .firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }

    private fun openGemini() {
        val bard = packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        try {
            startActivity((bard ?: Intent(Intent.ACTION_ASSIST)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Gemini non è disponibile su questo telefono", Toast.LENGTH_SHORT).show()
        }
    }

    /** Turns "find:Mattia" into the real contact as soon as the address book can be read. */
    private fun resolveSlots(): List<String> {
        val s = prefs.slots()
        if (!Contacts.canRead(this)) return s
        var changed = false
        val used = s.mapNotNull { Contacts.idOf(it) }.toMutableSet()
        for (i in s.indices) if (s[i].startsWith("find:")) {
            Contacts.find(this, s[i].removePrefix("find:"), used)?.let { s[i] = it.slotValue(); used.add(it.id); changed = true }
        }
        if (changed) prefs.saveSlots(s)
        return s
    }

    private fun callPerson(person: Person?, value: String) {
        if (!Contacts.canRead(this) || !Contacts.canCall(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 10)
            return
        }
        val num = person?.number
        if (num == null) {
            Toast.makeText(this, if (value.startsWith("find:")) "Non trovo ${value.removePrefix("find:")} in rubrica: tienilo premuto per sceglierlo" else "Questo contatto non ha un numero", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Contacts.callIntent(this, num))
    }

    private fun contactMenu(slot: Int, person: Person?, value: String) {
        val name = person?.name ?: value.removePrefix("find:")
        val items = arrayOf("Chiama", "Messaggio", "Scegli un altro contatto", "Metti un'app", "Lascia vuoto")
        dialog().setTitle(name)
            .setItems(items) { _, w ->
                when (w) {
                    0 -> callPerson(person, value)
                    1 -> person?.number?.let { startActivity(Contacts.smsIntent(it)) }
                    2 -> pickContactFor(slot)
                    3 -> pickAppFor(slot)
                    else -> setSlot(slot, "")
                }
            }.show()
    }

    private fun setSlot(slot: Int, value: String) {
        val s = prefs.slots(); s[slot] = value; prefs.saveSlots(s); buildStrip()
    }

    private fun fillSlot(slot: Int) {
        dialog().setTitle("Cosa metti qui?")
            .setItems(arrayOf("Un contatto della rubrica", "Un'app")) { _, w ->
                if (w == 0) pickContactFor(slot) else pickAppFor(slot)
            }.show()
    }

    private fun pickContactFor(slot: Int) {
        try { startActivityForResult(Contacts.pickIntent(), 200 + slot) } catch (e: Exception) {
            Toast.makeText(this, "Rubrica non disponibile", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode in 200 until 200 + SLOT_COUNT && resultCode == RESULT_OK) {
            Contacts.fromPick(this, data)?.let { setSlot(requestCode - 200, it.slotValue()) }
            if (!Contacts.canRead(this)) requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 10)
        }
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun launchableApps(): List<Pair<String, String>> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    private fun pickAppFor(slot: Int) {
        val all = launchableApps()
        dialog().setTitle("Scegli l'app")
            .setItems(all.map { it.second }.toTypedArray()) { _, i -> setSlot(slot, all[i].first) }
            .setNegativeButton("Annulla", null).show()
    }

    private fun slotMenu(slot: Int, pkg: String) {
        dialog().setTitle(icons.label(pkg))
            .setItems(arrayOf("Cambia app", "Metti un contatto", "Cambia icona di questa app", "Lascia vuoto")) { _, w ->
                when (w) {
                    0 -> pickAppFor(slot)
                    1 -> pickContactFor(slot)
                    2 -> pickIconFor(pkg)
                    else -> setSlot(slot, "")
                }
            }.show()
    }

    private fun pickIconFor(pkg: String) {
        Toast.makeText(this, "Cerco l'icona nei tuoi pacchetti…", Toast.LENGTH_SHORT).show()
        Thread {
            val packs = icons.iconPacks().filter { icons.packHas(pkg, it.first) }
            handler.post {
                val keys = listOf("", "mono", "orig") + packs.map { "pack:" + it.first }
                val labels = listOf("Come le altre (stile generale)", "Monocromatica a tema", "Originale") + packs.map { it.second }
                dialog().setTitle("Icona di ${icons.label(pkg)}")
                    .setItems(labels.toTypedArray()) { _, i ->
                        if (keys[i].isEmpty()) prefs.edit().remove("ov:$pkg").apply()
                        else prefs.edit().putString("ov:$pkg", keys[i]).apply()
                        buildStrip()
                    }.show()
            }
        }.start()
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    // ---------- media (Spotify etc.) ----------

    private fun notifAccess(): Boolean {
        val s = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(packageName)
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        if (alive) pickController(list ?: emptyList())
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { if (alive) updateMedia() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { if (alive) updateMedia() }
        override fun onSessionDestroyed() { if (alive) { pickController(emptyList()); connectMedia() } }
    }

    private fun connectMedia() {
        if (!notifAccess()) { controller = null; updateMedia(); return }
        try {
            val msm = getSystemService(MediaSessionManager::class.java)
            val comp = ComponentName(this, MediaListener::class.java)
            if (!sessionsListening) {
                msm.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
                sessionsListening = true
            }
            pickController(msm.getActiveSessions(comp))
        } catch (e: SecurityException) {
            controller = null; updateMedia()
        }
    }

    private fun pickController(list: List<MediaController>) {
        val c = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.packageName == "com.spotify.music" }
            ?: list.firstOrNull()
        if (c != null && c.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(mediaCallback)
        controller = c
        c?.registerCallback(mediaCallback, handler)
        updateMedia()
    }

    private fun updateMedia() {
        if (!::playBtn.isInitialized) return
        val c = controller
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        // M3 Expressive: round when paused, rounded square while playing
        playBtn.background = glassCard(palette.a1, 255, if (playing) 18f else 28f)
        playBtn.setImageDrawable(Glyph(if (playing) Glyph.PAUSE else Glyph.PLAY, palette.onA1))
        progress.playing = playing
        val emptyArt = glassCard(withAlpha(palette.onC3, 40), 255, 18f)
        if (c == null) {
            art.setImageDrawable(null); art.background = emptyArt
            if (!notifAccess()) {
                title.text = "Collega Spotify"
                artist.text = "Tocca qui e attiva l'accesso alle notifiche"
            } else {
                title.text = "Niente in riproduzione"
                artist.text = "Tocca per aprire Spotify"
            }
            progress.progress = 0f
            if (coverSeed != null) { coverSeed = null; coverKey = null; applyTheme(true) }
            return
        }
        val m = c.metadata
        title.text = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "—"
        artist.text = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: icons.label(c.packageName)
        val bmp = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bmp != null) { art.background = null; art.setImageBitmap(bmp) } else { art.setImageDrawable(null); art.background = emptyArt }
        // new cover → new palette, computed off the main thread
        val key = (m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "") + "|" + (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "") + "|" + (bmp != null)
        if (bmp != null && key != coverKey) {
            coverKey = key
            Thread {
                val seed = M3.seedFrom(bmp)
                handler.post { if (alive && seed != null && seed != coverSeed) { coverSeed = seed; if (prefs.getString("colorSource", "cover") == "cover") applyTheme(true) } }
            }.start()
        }
    }

    private val progressLoop = object : Runnable {
        override fun run() {
            val c = controller
            val st = c?.playbackState
            val dur = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (st != null && dur > 0) {
                var pos = st.position
                if (st.state == PlaybackState.STATE_PLAYING) {
                    pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
                }
                progress.progress = pos.coerceIn(0, dur).toFloat() / dur
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun togglePlay() {
        val c = controller
        if (c == null) { openPlayerApp(); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    private fun openPlayerApp() {
        if (controller == null && !notifAccess()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return
        }
        launch(controller?.packageName ?: "com.spotify.music")
    }

    // ---------- weather ----------

    private val weatherLoop = object : Runnable {
        override fun run() {
            Thread { loadWeather() }.start()
            handler.postDelayed(this, 15 * 60 * 1000L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastLocation(): Location? {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        lastLoc?.let { if (System.currentTimeMillis() - it.time < 10 * 60_000L) return it }
        val lm = getSystemService(LocationManager::class.java) ?: return null
        return lm.getProviders(true).mapNotNull {
            try { lm.getLastKnownLocation(it) } catch (e: Exception) { null }
        }.maxByOrNull { it.time }
    }

    private fun loadWeather() {
        val loc = lastLocation()
        val lat = loc?.latitude ?: ANZIO_LAT
        val lon = loc?.longitude ?: ANZIO_LON
        var place = "Anzio"
        if (loc != null) {
            try {
                @Suppress("DEPRECATION")
                val a = Geocoder(this, Locale.ITALIAN).getFromLocation(lat, lon, 1)
                place = a?.firstOrNull()?.locality ?: place
            } catch (e: Exception) { }
        }
        try {
            val w = WeatherRepo.fetch(lat, lon, place)
            handler.post {
                if (!alive) return@post
                weather = w
                weatherView.weather = w
                weatherAt = System.currentTimeMillis()
                weatherLoc = loc
            }
        } catch (e: Exception) {
            handler.post {
                if (weather == null) Toast.makeText(this, "Meteo non disponibile, riprovo tra poco", Toast.LENGTH_SHORT).show()
                handler.removeCallbacks(retry); handler.postDelayed(retry, 60_000)
            }
        }
    }

    private val retry = Runnable { Thread { loadWeather() }.start() }
}
