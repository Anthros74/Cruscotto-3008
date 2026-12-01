package it.antonio.cruscotto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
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
import kotlin.math.ceil

class MainActivity : Activity() {

    companion object {
        var current: MainActivity? = null
        private const val ANZIO_LAT = 41.4475
        private const val ANZIO_LON = 12.6270
        private val DEFAULT_APPS = listOf("com.google.android.youtube", "com.spotify.music", "com.waze", "com.google.android.apps.maps")
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var font: Typeface
    private var palette: Palette = Themes.all[0]
    private val handler = Handler(Looper.getMainLooper())
    private val icons by lazy { IconProvider(this) }

    private lateinit var root: LinearLayout
    private lateinit var clockCard: FrameLayout
    private lateinit var clock: ClockView
    private lateinit var gear: ImageButton
    private lateinit var weatherView: WeatherView
    private lateinit var mediaCard: LinearLayout
    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var progress: ProgressBar
    private lateinit var prevBtn: ImageButton
    private lateinit var playBtn: ImageButton
    private lateinit var nextBtn: ImageButton
    private lateinit var appsCard: LinearLayout

    private var weather: Weather? = null
    private var controller: MediaController? = null
    private var sessionsListening = false

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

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
        if (!prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.BLUETOOTH_CONNECT), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        hideBars()
        applyTheme()
        buildApps()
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
    }

    private fun hideBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---------- layout ----------

    private fun card(color: Int, radius: Float = 28f): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        setStroke(dp(1f), Color.argb(23, 255, 255, 255))
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f, margin: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(margin, margin, margin, margin) }

    private fun roundClip(v: View, radius: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(radius).toFloat())
            }
        }
        v.clipToOutline = true
    }

    private fun buildUi() {
        val gap = dp(7f)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(gap, gap, gap, gap)
        }

        // clock column
        clockCard = FrameLayout(this)
        clock = ClockView(this, font)
        clock.face = prefs.getInt("face", 0)
        clock.setOnClickListener {
            clock.face = clock.face + 1
            prefs.edit().putInt("face", clock.face).apply()
        }
        clockCard.addView(clock, FrameLayout.LayoutParams(-1, -1))
        gear = ImageButton(this).apply {
            background = null
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            contentDescription = "Impostazioni"
            setOnClickListener { openSettings() }
        }
        clockCard.addView(gear, FrameLayout.LayoutParams(dp(48f), dp(48f)).apply { setMargins(dp(8f), dp(8f), 0, 0) })
        root.addView(clockCard, lp(0, -1, 1f, gap))

        // weather column
        weatherView = WeatherView(this, font)
        weatherView.setOnClickListener {
            handler.removeCallbacks(weatherLoop); handler.post(weatherLoop)
            Toast.makeText(this, "Aggiorno il meteo…", Toast.LENGTH_SHORT).show()
        }
        root.addView(weatherView, lp(0, -1, 2f, gap))

        // right column: player + apps
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mediaCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(10f))
        }
        art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        roundClip(art, 20f)
        art.setOnClickListener { openPlayerApp() }
        mediaCard.setOnClickListener { openPlayerApp() }
        mediaCard.addView(art, LinearLayout.LayoutParams(-1, 0, 1f))
        title = TextView(this).apply {
            textSize = 16f; typeface = font; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8f), 0, 0)
        }
        artist = TextView(this).apply { textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        mediaCard.addView(title); mediaCard.addView(artist)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        mediaCard.addView(progress, LinearLayout.LayoutParams(-1, dp(10f)).apply { topMargin = dp(4f) })
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        prevBtn = ImageButton(this); playBtn = ImageButton(this); nextBtn = ImageButton(this)
        prevBtn.setOnClickListener { controller?.transportControls?.skipToPrevious() }
        nextBtn.setOnClickListener { controller?.transportControls?.skipToNext() }
        playBtn.setOnClickListener { togglePlay() }
        ctl.addView(prevBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        ctl.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        ctl.addView(playBtn, LinearLayout.LayoutParams(dp(52f), dp(52f)))
        ctl.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        ctl.addView(nextBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        mediaCard.addView(ctl, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6f) })
        right.addView(mediaCard, lp(-1, 0, 1.5f, 0).apply { bottomMargin = gap })

        appsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        right.addView(appsCard, lp(-1, 0, 1f, 0).apply { topMargin = gap })
        root.addView(right, lp(0, -1, 1f, gap))

        setContentView(root)
    }

    private fun applyTheme() {
        val base = Themes.byKey(prefs.getString("theme", null))
        palette = base.tinted(weather?.kind, weather?.day ?: true)
        root.setBackgroundColor(palette.bg)
        window.decorView.setBackgroundColor(palette.bg)
        clockCard.background = card(palette.panel)
        clock.palette = palette
        weatherView.palette = palette
        gear.setImageDrawable(Glyph(Glyph.SETTINGS, palette.mute))
        mediaCard.background = card(palette.panel)
        appsCard.background = card(palette.panel)
        title.setTextColor(palette.ink)
        artist.setTextColor(palette.mute)
        progress.progressTintList = android.content.res.ColorStateList.valueOf(palette.a2)
        progress.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(withAlpha(palette.ink, 40))
        prevBtn.background = card(withAlpha(palette.ink, 16), 22f)
        nextBtn.background = card(withAlpha(palette.ink, 16), 22f)
        playBtn.background = card(palette.a1, 26f)
        prevBtn.setImageDrawable(Glyph(Glyph.PREV, palette.ink))
        nextBtn.setImageDrawable(Glyph(Glyph.NEXT, palette.ink))
        updateMedia()
    }

    // ---------- apps ----------

    private fun chosenApps(): MutableList<String> {
        val saved = prefs.getString("apps", null)
        val list = saved?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_APPS
        return list.filter { packageManager.getLaunchIntentForPackage(it) != null }.toMutableList()
    }

    private fun buildApps() {
        appsCard.removeAllViews()
        val apps = chosenApps()
        val tiles: List<String?> = apps + listOf(null)
        val cols = 3
        val rows = ceil(tiles.size / cols.toDouble()).toInt()
        val mode = prefs.getString("icons", "mono") ?: "mono"
        for (r in 0 until rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until cols) {
                val i = r * cols + c
                if (i >= tiles.size) {
                    row.addView(View(this), lp(0, -1, 1f, dp(4f)))
                    continue
                }
                val pkg = tiles[i]
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = card(blend(palette.panel, palette.a1, 0.2f), 22f)
                }
                val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                val tv = TextView(this).apply { textSize = 11f; setTextColor(palette.a2); maxLines = 1; gravity = Gravity.CENTER; ellipsize = TextUtils.TruncateAt.END }
                if (pkg == null) {
                    iv.setImageDrawable(Glyph(Glyph.PLUS, palette.a2))
                    tv.text = "Aggiungi"
                    tile.setOnClickListener { pickApps() }
                } else {
                    iv.setImageDrawable(icons.icon(pkg, mode, palette))
                    tv.text = icons.label(pkg)
                    tile.setOnClickListener { launch(pkg) }
                    tile.setOnLongClickListener { confirmRemove(pkg); true }
                }
                tile.addView(iv, LinearLayout.LayoutParams(dp(40f), dp(40f)))
                tile.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4f), dp(2f), dp(4f), 0) })
                row.addView(tile, lp(0, -1, 1f, dp(4f)))
            }
            appsCard.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun confirmRemove(pkg: String) {
        dialog().setTitle("Togliere ${icons.label(pkg)}?")
            .setPositiveButton("Togli") { _, _ ->
                val list = chosenApps(); list.remove(pkg)
                prefs.edit().putString("apps", list.joinToString(",")).apply()
                buildApps()
            }
            .setNegativeButton("Annulla", null).show()
    }

    private fun pickApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val all = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val current = chosenApps()
        val checked = BooleanArray(all.size) { all[it].first in current }
        dialog().setTitle("App da mostrare (max 8)")
            .setMultiChoiceItems(all.map { it.second }.toTypedArray(), checked) { _, i, b -> checked[i] = b }
            .setPositiveButton("Salva") { _, _ ->
                val picked = all.indices.filter { checked[it] }.map { all[it].first }
                val ordered = current.filter { it in picked } + picked.filter { it !in current }
                if (ordered.size > 8) Toast.makeText(this, "Ne tengo 8, le prime scelte", Toast.LENGTH_SHORT).show()
                prefs.edit().putString("apps", ordered.take(8).joinToString(",")).apply()
                buildApps()
            }
            .setNegativeButton("Annulla", null).show()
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
        if (c?.sessionToken == controller?.sessionToken && c != null) return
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
        if (c == null) {
            art.setImageDrawable(null)
            art.background = card(blend(palette.panel, palette.a1, 0.35f), 20f)
            if (!notifAccess()) {
                title.text = "Collega Spotify"
                artist.text = "Tocca qui e attiva l'accesso alle notifiche"
            } else {
                title.text = "Niente in riproduzione"
                artist.text = "Tocca la copertina per aprire Spotify"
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
        if (bmp != null) { art.background = null; art.setImageBitmap(bmp) } else {
            art.setImageDrawable(null); art.background = card(blend(palette.panel, palette.a1, 0.35f), 20f)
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
                progress.progress = (pos.coerceIn(0, dur) * 1000 / dur).toInt()
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun togglePlay() {
        val c = controller
        if (c == null) { if (!notifAccess()) openNotifAccess() else openPlayerApp(); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    private fun openPlayerApp() {
        if (controller == null && !notifAccess()) { openNotifAccess(); return }
        val pkg = controller?.packageName ?: "com.spotify.music"
        launch(pkg)
    }

    private fun openNotifAccess() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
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

    // ---------- settings ----------

    private fun openSettings() {
        val items = arrayOf("Tema colori", "Icone delle app", "Auto: Bluetooth per l'avvio automatico", "Permessi", "Chiudi il cruscotto")
        dialog().setTitle("Cruscotto 3008")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickTheme()
                    1 -> pickIcons()
                    2 -> pickCar()
                    3 -> permissionsDialog()
                    4 -> finish()
                }
            }.show()
    }

    private fun pickTheme() {
        val cur = Themes.all.indexOfFirst { it.key == prefs.getString("theme", "terracotta") }.coerceAtLeast(0)
        dialog().setTitle("Tema colori")
            .setSingleChoiceItems(Themes.all.map { it.label }.toTypedArray(), cur) { d, i ->
                prefs.edit().putString("theme", Themes.all[i].key).apply()
                applyTheme(); buildApps(); d.dismiss()
            }.show()
    }

    private fun pickIcons() {
        val packs = icons.iconPacks()
        val keys = listOf("mono", "orig") + packs.map { "pack:" + it.first }
        val labels = listOf("Monocromatiche, colori del tema", "Originali") + packs.map { it.second }
        val cur = keys.indexOf(prefs.getString("icons", "mono")).coerceAtLeast(0)
        dialog().setTitle(if (packs.isEmpty()) "Icone (nessun pacchetto trovato)" else "Icone · ${packs.size} pacchetti trovati")
            .setSingleChoiceItems(labels.toTypedArray(), cur) { d, i ->
                prefs.edit().putString("icons", keys[i]).apply()
                buildApps(); d.dismiss()
            }.show()
    }

    @SuppressLint("MissingPermission")
    private fun pickCar() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2)
            Toast.makeText(this, "Consenti i dispositivi nelle vicinanze, poi riapri questa voce", Toast.LENGTH_LONG).show()
            return
        }
        val devices = getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.toList() ?: emptyList()
        if (devices.isEmpty()) {
            Toast.makeText(this, "Nessun dispositivo Bluetooth associato", Toast.LENGTH_LONG).show(); return
        }
        val saved = prefs.getString("car", "")
        val names = devices.map { (it.name ?: it.address) + if (it.address == saved) "  ✓" else "" }
        dialog().setTitle("Qual è la tua auto?")
            .setItems(names.toTypedArray()) { _, i ->
                prefs.edit().putString("car", devices[i].address).apply()
                val msg = if (Settings.canDrawOverlays(this)) "Fatto: si aprirà da solo quando sali in macchina"
                else "Salvato. Ora consenti \"Mostra sopra altre app\", serve per l'avvio automatico"
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (!Settings.canDrawOverlays(this)) openOverlaySettings()
            }
            .setNegativeButton("Annulla", null).show()
    }

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun permissionsDialog() {
        fun mark(ok: Boolean) = if (ok) "✓ " else "✗ "
        val loc = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bt = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val overlay = Settings.canDrawOverlays(this)
        val notif = notifAccess()
        val items = arrayOf(
            mark(loc) + "Posizione (meteo del posto in cui sei)",
            mark(bt) + "Dispositivi nelle vicinanze (riconoscere l'auto)",
            mark(overlay) + "Mostra sopra altre app (avvio automatico)",
            mark(notif) + "Accesso notifiche (vedere e comandare Spotify)"
        )
        dialog().setTitle("Permessi")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 3)
                    1 -> requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 4)
                    2 -> openOverlaySettings()
                    3 -> openNotifAccess()
                }
            }.show()
    }
}
