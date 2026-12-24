package it.antonio.cruscotto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** One scrolling page with every option: look, clock, icons, apps, car, permissions. */
class SettingsActivity : Activity() {

    private lateinit var sp: SharedPreferences
    private lateinit var list: LinearLayout
    private val icons by lazy { IconProvider(this) }
    private val handler = Handler(Looper.getMainLooper())
    private var packs: List<Pair<String, String>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sp = getSharedPreferences("cruscotto", MODE_PRIVATE)
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32f), dp(20f), dp(32f), dp(32f))
        }
        scroll.addView(list)
        setContentView(scroll)
        Thread { val p = icons.iconPacks(); handler.post { packs = p; render() } }.start()
    }

    override fun onResume() { super.onResume(); render() }

    private var palCache: Palette? = null
    private val pal: Palette get() = palCache ?: M3.base(this, sp).also { palCache = it }

    private fun render() {
        palCache = null
        val p = pal
        window.decorView.setBackgroundColor(p.bg)
        list.removeAllViews()

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = ImageView(this).apply {
            setImageDrawable(Glyph(Glyph.PREV, p.ink)); setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = glassCard(p.panel, 255, 22f); setOnClickListener { finish() }
        }
        head.addView(back, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        head.addView(TextView(this).apply {
            text = "Impostazioni"; textSize = 26f; setTextColor(p.ink); setPadding(dp(16f), 0, 0, 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        list.addView(head)

        section("Colori Material 3")
        val src = sp.getString("colorSource", "cover") ?: "cover"
        row("Da dove prendere i colori", M3.SOURCES.firstOrNull { it.first == src }?.second ?: "") {
            choose("Da dove prendere i colori", M3.SOURCES.map { it.second }, M3.SOURCES.indexOfFirst { it.first == src }) {
                sp.edit().putString("colorSource", M3.SOURCES[it].first).apply()
            }
        }
        val schemeStyle = sp.getInt("schemeStyle", 0)
        val presetKey = sp.getString("theme", null)
        row(if (src == "preset") "Tema" else "Tema quando non c'è musica", M3.preset(presetKey).label) {
            val all = M3.PRESETS.map { M3.palette(it.key, it.label, it.seed, schemeStyle) }
            chooseRich("Tema", all.map { swatch(it) }, M3.PRESETS.indexOf(M3.preset(presetKey))) { sp.edit().putString("theme", M3.PRESETS[it].key).apply() }
        }
        row("Stile dei colori", M3.STYLES[schemeStyle.coerceIn(0, 3)]) {
            choose("Stile dei colori", M3.STYLES, schemeStyle) { sp.edit().putInt("schemeStyle", it).apply() }
        }
        note("Con \"Copertina della musica\" tutta la plancia cambia colore a ogni brano, come fa Android con lo sfondo.")
        row("Livello di trasparenza", "${Glass.percent(sp)}%") { pickTransparency() }
        row("Sfondo", if (sp.getBoolean("bgAnim", true)) "Animato" else "Fermo") {
            choose("Sfondo", listOf("Animato", "Fermo"), if (sp.getBoolean("bgAnim", true)) 0 else 1) { sp.edit().putBoolean("bgAnim", it == 0).apply() }
        }
        val faces = ClockView.FACES
        val face = sp.getInt("face", 0).coerceIn(0, faces.size - 1)
        row("Quadrante dell'orologio", faces[face]) {
            choose("Quadrante", faces, face) { sp.edit().putInt("face", it).apply() }
        }

        section("Icone")
        val style = IconStyle.from(sp)
        val found = packs
        row("Stile delle icone", icons.sourceLabel(style.source) + if (found != null) "  ·  ${found.size} pacchetti trovati" else "") { pickSource() }
        row("Forma", IconStyle.SHAPES.firstOrNull { it.first == style.shape }?.second ?: "Squircle") {
            choose("Forma dello sfondo", IconStyle.SHAPES.map { it.second }, IconStyle.SHAPES.indexOfFirst { it.first == style.shape }) {
                sp.edit().putString("iconShape", IconStyle.SHAPES[it].first).apply()
            }
        }
        row("Dimensione", IconStyle.SIZES[style.size.coerceIn(0, 2)]) {
            choose("Dimensione", IconStyle.SIZES, style.size) { sp.edit().putInt("iconSize", it).apply() }
        }
        row("Nomi sotto le icone", if (style.labels) "Sì" else "No") {
            choose("Nomi sotto le icone", listOf("Sì", "No"), if (style.labels) 0 else 1) { sp.edit().putBoolean("labels", it == 0).apply() }
        }
        note("Per cambiare l'icona di una sola app, tienila premuta nel cruscotto.")

        section("App nel cruscotto")
        val slots = sp.slots()
        for (i in 0 until SLOT_COUNT) {
            val pkg = slots[i]
            val shown = when {
                pkg.isEmpty() -> "Vuoto (+)"
                pkg == GEMINI -> "Gemini"
                pkg.startsWith("find:") -> pkg.removePrefix("find:") + " (da cercare in rubrica)"
                pkg.startsWith("contact:") -> Contacts.load(this, pkg)?.name ?: "Contatto"
                else -> icons.label(pkg)
            }
            row("Posto ${i + 1}", shown) { pickSlot(i) }
        }

        section("Auto")
        row("Bluetooth della 3008", carLabel()) { pickCar() }
        note("Collegato alla 3008, il cruscotto si apre quando giri il telefono in orizzontale. In verticale non si apre mai.")
        row("Alla disconnessione", if (sp.getBoolean("closeOnDisconnect", true)) "Chiudi il cruscotto" else "Lascialo aperto") {
            choose("Quando scendi dall'auto", listOf("Chiudi il cruscotto", "Lascialo aperto"), if (sp.getBoolean("closeOnDisconnect", true)) 0 else 1) {
                sp.edit().putBoolean("closeOnDisconnect", it == 0).apply()
            }
        }

        section("Permessi")
        val loc = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bt = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val notif = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)
        row("Posizione, per il meteo", ok(loc)) { requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1) }
        row("Dispositivi nelle vicinanze, per riconoscere l'auto", ok(bt)) { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2) }
        row("Rubrica, per i contatti di famiglia", ok(Contacts.canRead(this))) { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 5) }
        row("Telefono, per chiamare con un tocco", ok(Contacts.canCall(this))) { requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 6) }
        row("Notifiche, per l'avviso fisso mentre sei in auto", ok(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        row("Mostra sopra altre app, per l'avvio automatico", ok(Settings.canDrawOverlays(this))) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        row("Accesso notifiche, per vedere e comandare Spotify", ok(notif)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        row("Batteria senza limiti (consigliato su Samsung)", "Apri") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        section("Diagnostica")
        row("Ultimi arresti e errori", "Apri") { showReport() }
        note("Se l'app si chiude da sola, apri qui e tocca Invia: mandami il testo in chat.")

        section("Versione")
        note("Cruscotto 3008 · rev " + try { packageManager.getPackageInfo(packageName, 0).longVersionCode } catch (e: Exception) { 0L })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode in 200 until 200 + SLOT_COUNT && resultCode == RESULT_OK) {
            Contacts.fromPick(this, data)?.let { val s = sp.slots(); s[requestCode - 200] = it.slotValue(); sp.saveSlots(s) }
            render()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    /** Slider 0–70 %: 0 is solid Material 3, higher lets the moving background show through the cards. */
    private fun pickTransparency() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24f), dp(12f), dp(24f), 0) }
        val label = TextView(this).apply { textSize = 18f; gravity = Gravity.CENTER }
        val bar = android.widget.SeekBar(this).apply { max = 70; progress = Glass.percent(sp) }
        fun show(v: Int) { label.text = if (v == 0) "0% · Material pieno" else "$v%" }
        show(bar.progress)
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, fromUser: Boolean) { show(v) }
            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
        })
        box.addView(label); box.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12f) })
        dialog().setTitle("Livello di trasparenza").setView(box)
            .setPositiveButton("Salva") { _, _ -> sp.edit().putInt("glassPct", bar.progress).apply(); render() }
            .setNegativeButton("Annulla", null).show()
    }

    private fun showReport() {
        val text = Diagnostics.report(this)
        val tv = TextView(this).apply {
            this.text = text; textSize = 12f; setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE; setPadding(dp(20f), dp(8f), dp(20f), dp(8f))
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        dialog().setTitle("Diagnostica").setView(scroll)
            .setPositiveButton("Invia") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invia diagnostica"))
            }
            .setNeutralButton("Azzera") { _, _ -> Diagnostics.clear(this); Toast.makeText(this, "Registro azzerato", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("Chiudi", null).show()
    }

    private fun ok(b: Boolean) = if (b) "Attivo" else "Da attivare"

    private fun section(t: String) {
        list.addView(TextView(this).apply {
            text = t; textSize = 14f; setTextColor(pal.a1); typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(4f), dp(24f), 0, dp(8f))
        })
    }

    private fun note(t: String) {
        list.addView(TextView(this).apply { text = t; textSize = 13f; setTextColor(pal.mute); setPadding(dp(4f), dp(6f), 0, 0) })
    }

    private fun row(t: String, value: String, onClick: () -> Unit) {
        val p = pal
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
            background = glassCard(p.panel, 255, 18f)
            setOnClickListener { onClick() }
        }
        r.addView(TextView(this).apply { text = t; textSize = 16f; setTextColor(p.ink) }, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(TextView(this).apply { text = value; textSize = 14f; setTextColor(p.a2); gravity = Gravity.END })
        list.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) })
    }

    /** "●●● Name" with the theme's own colours, so the list shows what each theme looks like. */
    private fun swatch(t: Palette): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        for (c in listOf(t.a1, t.a2, t.a3) + t.tiles.take(3).map { it.first }) {
            val st = sb.length; sb.append("● ")
            sb.setSpan(android.text.style.ForegroundColorSpan(c), st, st + 1, 0)
        }
        sb.append("  ").append(t.label)
        return sb
    }

    private fun chooseRich(title: String, items: List<CharSequence>, current: Int, onPick: (Int) -> Unit) {
        dialog().setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), current) { d, i -> onPick(i); d.dismiss(); render() }
            .setNegativeButton("Annulla", null).show()
    }

    private fun choose(title: String, items: List<String>, current: Int, onPick: (Int) -> Unit) {
        dialog().setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), current) { d, i -> onPick(i); d.dismiss(); render() }
            .setNegativeButton("Annulla", null).show()
    }

    private fun pickSource() {
        val found = packs ?: icons.iconPacks()
        val keys = listOf("mono", "orig") + found.map { "pack:" + it.first }
        val labels = listOf("Monocromatiche, colori del tema", "Originali") + found.map { it.second }
        val cur = keys.indexOf(sp.getString("iconSrc", "mono")).coerceAtLeast(0)
        choose(if (found.isEmpty()) "Stile icone (nessun pacchetto trovato)" else "Stile icone · ${found.size} pacchetti", labels, cur) {
            sp.edit().putString("iconSrc", keys[it]).apply()
        }
    }

    private fun pickSlot(slot: Int) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
        val labels = listOf("Vuoto (+)", "Un contatto della rubrica…", "Gemini") + apps.map { it.second }
        dialog().setTitle("Posto ${slot + 1}")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i == 1) {
                    try { startActivityForResult(Contacts.pickIntent(), 200 + slot) } catch (e: Exception) { }
                    return@setItems
                }
                val s = sp.slots(); s[slot] = when (i) { 0 -> ""; 2 -> GEMINI; else -> apps[i - 3].first }; sp.saveSlots(s); render()
            }.setNegativeButton("Annulla", null).show()
    }

    @SuppressLint("MissingPermission")
    private fun carLabel(): String {
        val addr = sp.getString("car", "") ?: ""
        if (addr.isEmpty()) return "Non scelto"
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return addr
        return try {
            getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.firstOrNull { it.address == addr }?.name ?: addr
        } catch (e: Exception) { addr }
    }

    @SuppressLint("MissingPermission")
    private fun pickCar() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2)
            Toast.makeText(this, "Consenti \"Dispositivi nelle vicinanze\", poi tocca di nuovo", Toast.LENGTH_LONG).show()
            return
        }
        val devices = getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.toList() ?: emptyList()
        if (devices.isEmpty()) { Toast.makeText(this, "Nessun dispositivo Bluetooth associato", Toast.LENGTH_LONG).show(); return }
        dialog().setTitle("Qual è la tua auto?")
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                sp.edit().putString("car", devices[i].address).apply()
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Ora attiva \"Mostra sopra altre app\": serve per l'avvio automatico", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                render()
            }.setNegativeButton("Annulla", null).show()
    }
}
