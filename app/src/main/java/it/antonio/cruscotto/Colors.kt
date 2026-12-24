@file:Suppress("RestrictedApi")

package it.antonio.cruscotto

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import com.google.android.material.color.utilities.Blend
import com.google.android.material.color.utilities.DynamicScheme
import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.QuantizerCelebi
import com.google.android.material.color.utilities.SchemeExpressive
import com.google.android.material.color.utilities.SchemeFidelity
import com.google.android.material.color.utilities.SchemeTonalSpot
import com.google.android.material.color.utilities.SchemeVibrant
import com.google.android.material.color.utilities.Score
import com.google.android.material.color.utilities.TonalPalette

/**
 * Material 3 dark scheme for the dashboard.
 * bg/panel/ink/mute = surface roles, a1 = primary, a2 = tertiary, a3 = secondary,
 * c1/c3 = primary and tertiary containers, tiles = extra containers on evenly spaced hues,
 * so every tile gets its own colour that still belongs to the palette.
 */
data class Palette(
    val key: String, val label: String,
    val bg: Int, val panel: Int, val panelHigh: Int, val ink: Int, val mute: Int, val outline: Int,
    val a1: Int, val onA1: Int, val a2: Int, val a3: Int,
    val c1: Int, val onC1: Int, val c3: Int, val onC3: Int,
    val tiles: List<Pair<Int, Int>>,
    // Lavagna (Studio Deer): the board leans toward the cover, the track takes its colour
    val board1: Int = 0xFF2546B0.toInt(), val board2: Int = 0xFF14236B.toInt(), val board3: Int = 0xFF060B26.toInt(),
    val track: Int = 0xFF2FC0F7.toInt(), val trackDeep: Int = 0xFF1A6FD6.toInt(), val orange: Int = 0xFFF97A26.toInt()
) {
    fun tile(i: Int): Pair<Int, Int> = tiles[((i % tiles.size) + tiles.size) % tiles.size]
}

data class Preset(val key: String, val label: String, val seed: Int)

object M3 {
    val STYLES = listOf("Tonale (sobrio)", "Vivace", "Espressivo", "Fedele al colore")
    val SOURCES = listOf("cover" to "Copertina della musica", "system" to "Sfondo del telefono (Material You)", "preset" to "Tema fisso")

    val PRESETS = listOf(
        Preset("terracotta", "Terracotta", 0xFFE0794F.toInt()), Preset("notte", "Blu notte", 0xFF3D5AFE.toInt()),
        Preset("salvia", "Salvia", 0xFF9FC49A.toInt()), Preset("bordeaux", "Bordeaux", 0xFFC8445E.toInt()),
        Preset("oceano", "Oceano", 0xFF3FA7C9.toInt()), Preset("ambra", "Ambra", 0xFFF0A830.toInt()),
        Preset("lavanda", "Lavanda", 0xFFA98BE0.toInt()), Preset("grafite", "Grafite", 0xFF8FA3B8.toInt()),
        Preset("smeraldo", "Smeraldo", 0xFF2FBF8F.toInt()), Preset("corallo", "Corallo", 0xFFFF7A62.toInt()),
        Preset("rosa", "Rosa antico", 0xFFD88FA3.toInt()), Preset("petrolio", "Petrolio e oro", 0xFF2E9C95.toInt()),
        Preset("ocra", "Ocra e blu", 0xFFE0A82E.toInt()), Preset("mirtillo", "Mirtillo", 0xFF6A6FE0.toInt()),
        Preset("lime", "Lime", 0xFFB5D334.toInt()), Preset("ghiaccio", "Ghiaccio", 0xFF8CC8F0.toInt()),
        Preset("tramonto", "Tramonto", 0xFFFF8A50.toInt()), Preset("cioccolato", "Cioccolato", 0xFFC08A5A.toInt())
    )

    fun preset(key: String?): Preset = PRESETS.firstOrNull { it.key == key } ?: PRESETS[0]

    private fun scheme(seed: Int, style: Int): DynamicScheme {
        val h = Hct.fromInt(seed)
        return when (style) {
            1 -> SchemeVibrant(h, true, 0.0)
            2 -> SchemeExpressive(h, true, 0.0)
            3 -> SchemeFidelity(h, true, 0.0)
            else -> SchemeTonalSpot(h, true, 0.0)
        }
    }

    fun palette(key: String, label: String, seed: Int, style: Int): Palette {
        val s = scheme(seed, style)
        val p = s.primaryPalette; val sec = s.secondaryPalette; val t = s.tertiaryPalette
        val n = s.neutralPalette; val nv = s.neutralVariantPalette
        val hue = Hct.fromInt(p.tone(40)).hue
        val chroma = when (style) { 1 -> 52.0; 2 -> 44.0; 3 -> maxOf(30.0, Hct.fromInt(seed).chroma); else -> 38.0 }
        // eight tiles, eight hues 45° apart, alternating two depths so neighbours never look alike
        val tiles = (0 until 8).map { i ->
            val tp = TonalPalette.fromHueAndChroma((hue + 22.5 + i * 45.0) % 360.0, chroma)
            tp.tone(if (i % 2 == 0) 30 else 38) to tp.tone(92)
        }
        // Lavagna: Deer base colours, nudged toward the cover so nothing clashes
        val seedHct = Hct.fromInt(seed)
        val soft = TonalPalette.fromHueAndChroma(seedHct.hue, seedHct.chroma.coerceIn(20.0, 44.0))
        val vivid = TonalPalette.fromHueAndChroma(seedHct.hue, maxOf(seedHct.chroma, 56.0))
        val b1 = blend(0xFF2546B0.toInt(), soft.tone(30), 0.38f)
        val b2 = blend(0xFF14236B.toInt(), soft.tone(16), 0.38f)
        val b3 = blend(0xFF060B26.toInt(), soft.tone(6), 0.30f)
        val trk = vivid.tone(72); val trkDeep = vivid.tone(45)
        val cream = 0xFFFFF8E6.toInt()
        val appTiles = listOf(trkDeep to cream, blend(trkDeep, 0xFF6236CC.toInt(), 0.5f) to cream, blend(b1, 0xFF14236B.toInt(), 0.4f) to cream) + tiles
        return Palette(
            key, label,
            bg = n.tone(6), panel = n.tone(12), panelHigh = n.tone(22), ink = n.tone(90), mute = nv.tone(80), outline = nv.tone(60),
            a1 = p.tone(80), onA1 = p.tone(20), a2 = t.tone(82), a3 = sec.tone(80),
            c1 = p.tone(30), onC1 = p.tone(90), c3 = t.tone(30), onC3 = t.tone(90),
            tiles = appTiles,
            board1 = b1, board2 = b2, board3 = b3, track = trk, trackDeep = trkDeep,
            orange = Blend.harmonize(0xFFF97A26.toInt(), seed)
        )
    }

    /** Wallpaper colour chosen by One UI (Material You). */
    fun systemSeed(ctx: Context): Int = ctx.getColor(android.R.color.system_accent1_500)

    /** Palette that applies when the cover is not driving the colours. */
    fun base(ctx: Context, prefs: SharedPreferences): Palette {
        val style = prefs.getInt("schemeStyle", 0)
        return if (prefs.getString("colorSource", "cover") == "system") palette("system", "Material You", systemSeed(ctx), style)
        else { val pr = preset(prefs.getString("theme", null)); palette(pr.key, pr.label, pr.seed, style) }
    }

    /** Dominant, most "Material" colour of an album cover, the same way Android picks one from a wallpaper. */
    fun seedFrom(bmp: Bitmap): Int? = try {
        val small = Bitmap.createScaledBitmap(bmp.copy(Bitmap.Config.ARGB_8888, false), 96, 96, true)
        val px = IntArray(96 * 96)
        small.getPixels(px, 0, 96, 0, 0, 96, 96)
        Score.score(QuantizerCelebi.quantize(px, 128)).firstOrNull()
    } catch (e: Exception) { null }

    fun mix(a: Palette, b: Palette, f: Float): Palette = Palette(
        b.key, b.label,
        blend(a.bg, b.bg, f), blend(a.panel, b.panel, f), blend(a.panelHigh, b.panelHigh, f), blend(a.ink, b.ink, f),
        blend(a.mute, b.mute, f), blend(a.outline, b.outline, f),
        blend(a.a1, b.a1, f), blend(a.onA1, b.onA1, f), blend(a.a2, b.a2, f), blend(a.a3, b.a3, f),
        blend(a.c1, b.c1, f), blend(a.onC1, b.onC1, f), blend(a.c3, b.c3, f), blend(a.onC3, b.onC3, f),
        a.tiles.zip(b.tiles).map { (x, y) -> blend(x.first, y.first, f) to blend(x.second, y.second, f) },
        blend(a.board1, b.board1, f), blend(a.board2, b.board2, f), blend(a.board3, b.board3, f),
        blend(a.track, b.track, f), blend(a.trackDeep, b.trackDeep, f), blend(a.orange, b.orange, f)
    )
}
