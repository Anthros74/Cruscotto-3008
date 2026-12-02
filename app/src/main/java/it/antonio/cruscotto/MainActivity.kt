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
import android.widget.ProgressBar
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
    private var palette: Palette = Themes.all[0]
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
    private lateinit var progress: ProgressBar
    private lateinit var prevBtn: ImageButton
    private lateinit var playBtn: ImageButton
    private lateinit var nextBtn: ImageButton
    private lateinit var strip: LinearLayout

    private var weather: Weather? = null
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
    }

    override fun onPause() {
        handler.removeCallbacks(weatherLoop)
        handler.removeCallbacks(progressLoop)
        super.onPause()
    }

    override fun onDestroy() {
        if (current === this) current = null
        controller?.unregisterCallback(mediaCallback)
        if (sessionsListening) {
            try { getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) { }
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
        buildStrip()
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
            textSize = 11f
            val code = try { packageManager.getPackageInfo(packageName, 0).longVersionCode } catch (e: Exception) { 0L }
            text = "rev $code"
        }
        clockCard.addView(rev, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12f) })
        content.addView(clockCard, lp(0, -1, 1f))

        // 2. weather
        weatherView = WeatherView(this, font)
        weatherView.setOnClickListener {
            handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
            Toast.makeText(this, "Aggiorno il meteo…", Toast.LENGTH_SHORT).show()
        }
        content.addView(weatherView, lp(0, -1, 2f).apply { leftMargin = gap })

        // 3. player: whole square cover, then title, progress, controls
        mediaCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(10f))
            setOnClickListener { openPlayerApp() }
        }
        val artBox = FrameLayout(this)
        art = SquareImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        roundClip(art, 18f)
        art.setOnClickListener { openPlayerApp() }
        artBox.addView(art, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        mediaCard.addView(artBox, lp(-1, 0, 1f))
        title = TextView(this).apply {
            textSize = 16f; typeface = font; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8f), 0, 0)
        }
        artist = TextView(this).apply { textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        mediaCard.addView(title); mediaCard.addView(artist)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        mediaCard.addView(progress, lp(-1, dp(8f)).apply { topMargin = dp(6f) })
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        prevBtn = ImageButton(this); playBtn = ImageButton(this); nextBtn = ImageButton(this)
        for (b in listOf(prevBtn, playBtn, nextBtn)) { b.scaleType = ImageView.ScaleType.FIT_CENTER; b.setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) }
        prevBtn.setOnClickListener { controller?.transportControls?.skipToPrevious() }
        nextBtn.setOnClickListener { controller?.transportControls?.skipToNext() }
        playBtn.setOnClickListener { togglePlay() }
        ctl.addView(prevBtn, lp(dp(42f), dp(42f)))
        ctl.addView(View(this), lp(0, 1, 1f))
        ctl.addView(playBtn, lp(dp(50f), dp(50f)))
        ctl.addView(View(this), lp(0, 1, 1f))
        ctl.addView(nextBtn, lp(dp(42f), dp(42f)))
        mediaCard.addView(ctl, lp(-1, -2).apply { topMargin = dp(6f) })
        content.addView(mediaCard, lp(0, -1, 1f).apply { leftMargin = gap })

        // 4. app strip: four slots + settings
        strip = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(strip, lp(dp(84f), -1).apply { leftMargin = gap })

        setContentView(root)
    }

    private fun applyTheme() {
        glass = prefs.getInt("glass", 1)
        val base = Themes.byKey(prefs.getString("theme", null))
        palette = base.tinted(weather?.kind, weather?.day ?: true)
        val a = Glass.panelAlpha(glass)
        window.decorView.setBackgroundColor(palette.bg)
        backdrop.palette = palette
        backdrop.animated = prefs.getBoolean("bgAnim", true)
        clockCard.background = glassCard(palette.panel, a)
        clock.palette = palette
        rev.setTextColor(withAlpha(palette.mute, 170))
        weatherView.palette = palette
        weatherView.skyAlpha = Glass.skyAlpha(glass)
        roundClip(weatherView, 28f)
        mediaCard.background = glassCard(palette.panel, a)
        title.setTextColor(palette.ink)
        artist.setTextColor(palette.mute)
        progress.progressTintList = ColorStateList.valueOf(palette.a2)
        progress.progressBackgroundTintList = ColorStateList.valueOf(withAlpha(palette.ink, 40))
        prevBtn.background = glassCard(palette.ink, 20, 21f)
        nextBtn.background = glassCard(palette.ink, 20, 21f)
        playBtn.background = glassCard(palette.a1, 255, 25f)
        prevBtn.setImageDrawable(Glyph(Glyph.PREV, palette.ink))
        nextBtn.setImageDrawable(Glyph(Glyph.NEXT, palette.ink))
        updateMedia()
        buildStrip()
    }

    // ---------- app strip ----------

    private fun buildStrip() {
        strip.removeAllViews()
        val style = IconStyle.from(prefs)
        val iconDp = when (style.size) { 0 -> 34f; 2 -> 50f; else -> 42f }
        val px = dp(iconDp)
        val slots = resolveSlots()
        val a = Glass.panelAlpha(glass)
        for ((i, value) in slots.withIndex()) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = glassCard(palette.panel, a, 22f)
            }
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            val tv = TextView(this).apply {
                textSize = 11f; setTextColor(palette.a2); maxLines = 1; gravity = Gravity.CENTER
                ellipsize = TextUtils.TruncateAt.END
            }
            var showLabel = style.labels
            when {
                value.startsWith("contact:") || value.startsWith("find:") -> {
                    val person = Contacts.load(this, value)
                    val fallback = value.removePrefix("find:").substringBefore(" ")
                    val colour = blend(palette.panel, palette.a1, 0.55f)
                    iv.setImageBitmap(Contacts.avatar(this, person, if (value.startsWith("find:")) fallback else "?", colour, palette.ink, px))
                    tv.text = person?.firstName ?: fallback
                    showLabel = true
                    tile.setOnClickListener { callPerson(person, value) }
                    tile.setOnLongClickListener { contactMenu(i, person, value); true }
                }
                value.isNotEmpty() && packageManager.getLaunchIntentForPackage(value) != null -> {
                    val src = prefs.getString("ov:$value", null) ?: style.source
                    iv.setImageDrawable(icons.render(value, src, style, palette, px))
                    tv.text = icons.label(value)
                    tile.setOnClickListener { launch(value) }
                    tile.setOnLongClickListener { slotMenu(i, value); true }
                }
                else -> {
                    iv.setImageDrawable(Glyph(Glyph.PLUS, palette.a2))
                    iv.alpha = 0.8f
                    tv.text = "Aggiungi"
                    showLabel = true
                    tile.setOnClickListener { fillSlot(i) }
                }
            }
            tile.addView(iv, lp(px, px))
            if (showLabel) tile.addView(tv, lp(-1, -2).apply { setMargins(dp(4f), dp(4f), dp(4f), 0) })
            strip.addView(tile, lp(-1, 0, 1f).apply { bottomMargin = dp(8f) })
        }
        val gear = ImageButton(this).apply {
            setImageDrawable(Glyph(Glyph.SETTINGS, palette.ink))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = glassCard(palette.panel, a, 22f)
            contentDescription = "Impostazioni"
            setOnClickListener { openSettings() }
        }
        strip.addView(gear, lp(-1, dp(46f)))
    }

    /** Turns "find:Mattia" into the real contact as soon as the address book can be read. */
    private fun resolveSlots(): List<String> {
        val s = prefs.slots()
        if (!Contacts.canRead(this)) return s
        var changed = false
        for (i in s.indices) if (s[i].startsWith("find:")) {
            Contacts.find(this, s[i].removePrefix("find:"))?.let { s[i] = it.slotValue(); changed = true }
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
        pickController(list ?: emptyList())
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { updateMedia() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { updateMedia() }
        override fun onSessionDestroyed() { pickController(emptyList()); connectMedia() }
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
        playBtn.setImageDrawable(Glyph(if (playing) Glyph.PAUSE else Glyph.PLAY, palette.bg))
        val emptyArt = glassCard(blend(palette.panel, palette.a1, 0.35f), 255, 18f)
        if (c == null) {
            art.setImageDrawable(null); art.background = emptyArt
            if (!notifAccess()) {
                title.text = "Collega Spotify"
                artist.text = "Tocca qui e attiva l'accesso alle notifiche"
            } else {
                title.text = "Niente in riproduzione"
                artist.text = "Tocca per aprire Spotify"
            }
            progress.progress = 0
            return
        }
        val m = c.metadata
        title.text = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "—"
        artist.text = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: icons.label(c.packageName)
        val bmp = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bmp != null) { art.background = null; art.setImageBitmap(bmp) } else { art.setImageDrawable(null); art.background = emptyArt }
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
                progress.progress = (pos.coerceIn(0, dur) * 1000 / dur).toInt()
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
                weather = w
                weatherView.weather = w
                applyTheme()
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
