package com.byeonggon.latent.enhance

import android.util.Xml
import androidx.annotation.StringRes
import com.byeonggon.latent.R
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a Lightroom preset asks for that this app cannot do, in the groups it is told to the person in. */
enum class Unsupported(@StringRes val label: Int) {
    WHITE_BALANCE(R.string.preset_skip_white_balance),
    CALIBRATION(R.string.preset_skip_calibration),
    PARAMETRIC_CURVE(R.string.preset_skip_parametric),
    LENS(R.string.preset_skip_lens),
    GEOMETRY(R.string.preset_skip_geometry),
    DETAIL(R.string.preset_skip_detail),
    EFFECTS(R.string.preset_skip_effects),
    GRADING(R.string.preset_skip_grading),
    PROFILE(R.string.preset_skip_profile),
    MASKS(R.string.preset_skip_masks),
    OTHER(R.string.preset_skip_other),
}

/** What an edit holds that a Lightroom preset has no place for, so that [LightroomPreset.write] leaves it out. */
enum class LeftOut(@StringRes val label: Int) {
    LUT(R.string.preset_left_lut),
    MASKS(R.string.preset_left_masks),
    SPOTS(R.string.preset_left_spots),
    GLOW(R.string.preset_left_glow),
    OLD_AUTO(R.string.preset_left_old_auto),
}

/** A look read from a Lightroom preset or a photo's develop settings: its [name] if it has one, the [edit] it comes to, how many [used] settings went into it, and what was [skipped]. */
data class ImportedPreset(val name: String?, val edit: PhotoEdit, val used: Int, val skipped: Set<Unsupported>)

/**
 * Reads the XMP files of Lightroom (presets, and the develop settings of a photo's sidecar) into a
 * [PhotoEdit]. Settings are in the "crs" namespace, as attributes of the description or as elements;
 * a curve is a list of points. The `.lrtemplate` files of Lightroom Classic before 7.3 hold the same settings
 * under the same names ([LightroomTemplate]) and are read onto the same scales. Tones and colours map onto the look of an edit: exposure, contrast,
 * highlights, shadows, whites, blacks, relative white balance, texture, clarity, dehaze, vibrance,
 * saturation, colour mixer, colour grading, point curves, vignette, grain and the detail settings.
 */
object LightroomPreset {
    private const val CRS = "http://ns.adobe.com/camera-raw-settings/1.0/"
    private const val LARGEST = 2_000_000

    /** Reads [input]; null when it is not a file of settings, or cannot be read. */
    fun parse(input: InputStream): ImportedPreset? {
        val settings = try {
            val bytes = input.readNBytes(LARGEST)
            // A `.lrtemplate` is told by how it starts, not by its name: a document's name is whatever its provider says.
            val start = String(bytes, 0, minOf(bytes.size, 64), Charsets.UTF_8)
            if (LightroomTemplate.looksLikeOne(start)) templateSettings(String(bytes, Charsets.UTF_8)) else readSettings(bytes.inputStream())
        } catch (e: IOException) {
            return null
        } catch (e: XmlPullParserException) {
            return null
        } ?: return null
        return settings.toPreset()
    }

    private class Settings(val values: Map<String, String>, val lists: Map<String, List<String>>) {
        /** The number under [key]; none for what is not one, "NaN" and "Infinity" among them. */
        fun number(key: String): Float? = values[key]?.trim()?.removePrefix("+")?.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    /**
     * The settings of a `.lrtemplate`, under the keys an XMP has them: the same names without the prefix, a curve
     * as numbers in a row where the XMP has pairs. None when it is no develop preset (an export or metadata
     * preset is the same kind of file).
     */
    private fun templateSettings(text: String): Settings? {
        val file = try {
            LightroomTemplate.read(text)
        } catch (e: LightroomTemplate.NotATemplate) {
            return null
        }
        if ((file.named["type"] ?: "Develop") != "Develop") return null
        val settings = (file.named["value"] as? LightroomTemplate.Table)?.named?.get("settings") as? LightroomTemplate.Table ?: return null
        val values = LinkedHashMap<String, String>()
        val lists = LinkedHashMap<String, List<String>>()
        for ((key, value) in settings.named) {
            when (value) {
                is LightroomTemplate.Raw -> values[key] = value.text
                // "EnableDetail = true" and its like say that a panel is on, as it is unless a preset turns it off.
                is Boolean -> if (!(value && key.startsWith("Enable"))) values[key] = if (value) "True" else "False"
                is String -> values[key] = value
                is LightroomTemplate.Table -> if (key in CURVES) {
                    lists[key] = value.listed.filterIsInstance<LightroomTemplate.Raw>().chunked(2).filter { it.size == 2 }.map { (x, y) -> "${x.text}, ${y.text}" }
                } else if (value.named.isNotEmpty() || value.listed.isNotEmpty()) {
                    // Masks, a profile's table and the like: there, and not taken.
                    lists[key] = emptyList()
                }
            }
        }
        (file.named["title"] as? String ?: file.named["internalName"] as? String)?.let { values["Name"] = it }
        return Settings(values, lists)
    }

    private fun readSettings(input: InputStream): Settings? {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(input, null)
        }
        val values = LinkedHashMap<String, String>()
        val lists = LinkedHashMap<String, MutableList<String>>()
        val prefixes = HashSet<String>()
        var property: String? = null
        // The setting whose list the item being read belongs to: a setting written inside the item ends before it does.
        var itemOf: String? = null
        val text = StringBuilder()
        val item = StringBuilder()
        var found = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name
                    val local = tag.substringAfter(':')
                    if (local == "Description") {
                        for (index in 0 until parser.attributeCount) {
                            val name = parser.getAttributeName(index)
                            if (name.startsWith("xmlns:") && parser.getAttributeValue(index) == CRS) prefixes += name.removePrefix("xmlns:")
                        }
                        for (index in 0 until parser.attributeCount) {
                            val name = parser.getAttributeName(index)
                            if (':' in name && name.substringBefore(':') in prefixes) {
                                values[name.substringAfter(':')] = parser.getAttributeValue(index)
                                found = true
                            }
                        }
                    } else if (local == "li" && property != null) {
                        itemOf = property
                        item.clear()
                    } else if (':' in tag && tag.substringBefore(':') in prefixes) {
                        property = local
                        text.clear()
                        found = true
                    }
                }
                XmlPullParser.TEXT -> if (itemOf != null) item.append(parser.text) else if (property != null) text.append(parser.text)
                XmlPullParser.END_TAG -> {
                    val tag = parser.name
                    val local = tag.substringAfter(':')
                    val list = itemOf
                    if (local == "li" && list != null) {
                        lists.getOrPut(list) { ArrayList() } += item.toString().trim()
                        itemOf = null
                    } else if (property != null && local == property && ':' in tag && tag.substringBefore(':') in prefixes) {
                        if (property !in lists && text.isNotBlank()) values[property] = text.toString().trim()
                        property = null
                    }
                }
            }
            event = parser.next()
        }
        return if (found) Settings(values, lists) else null
    }

    // Keys that say what the file is, not what it does.
    private val ABOUT_THE_FILE = setOf(
        "PresetType", "Cluster", "UUID", "SupportsAmount", "SupportsAmount2", "SupportsColor", "SupportsMonochrome", "SupportsHighDynamicRange",
        "SupportsNormalDynamicRange", "SupportsSceneReferred", "SupportsOutputReferred", "CameraModelRestriction", "Copyright", "ContactInfo",
        "Version", "ProcessVersion", "HasSettings", "CompatibleVersion", "Group", "Name", "SortName", "ShortName", "Description", "ToneCurveName2012",
        "AlreadyApplied", "RawFileName", "Rating", "Label", "Title", "Look", "LookTable",
    )

    private val CURVES = listOf("ToneCurvePV2012", "ToneCurvePV2012Red", "ToneCurvePV2012Green", "ToneCurvePV2012Blue")
    private val BANDS = listOf("Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta")

    /** The settings that are taken, by the keys they are under. */
    private fun Settings.toPreset(): ImportedPreset {
        val taken = HashSet<String>()
        val neutralTaken = HashSet<String>()
        fun scaled(key: String, divisor: Float, low: Float = -1f, high: Float = 1f): Float {
            val value = number(key) ?: return 0f
            taken += key
            return (value / divisor).coerceIn(low, high)
        }
        fun centered(key: String, neutral: Float, lowReach: Float, highReach: Float, active: Boolean): Float {
            val value = number(key) ?: return 0f
            if (!active || abs(value - neutral) <= 0.001f) {
                neutralTaken += key
                return 0f
            }
            taken += key
            return if (value >= neutral) {
                ((value - neutral) / highReach).coerceIn(0f, 1f)
            } else {
                ((value - neutral) / lowReach).coerceIn(-1f, 0f)
            }
        }

        val vignetteAmount = scaled("PostCropVignetteAmount", 100f)
        val grainAmount = scaled("GrainAmount", 100f, 0f, 1f)
        val sharpeningAmount = scaled("Sharpness", 150f, 0f, 1f)
        val adjustments = Adjustments(
            exposure = scaled("Exposure2012", 1f, -3f, 3f),
            contrast = scaled("Contrast2012", 100f),
            highlights = scaled("Highlights2012", 100f),
            shadows = scaled("Shadows2012", 100f),
            whites = scaled("Whites2012", 100f),
            blacks = scaled("Blacks2012", 100f),
            // Only the relative white balance of a preset is meant to be given to other photos.
            temperature = scaled("IncrementalTemperature", 100f),
            tint = scaled("IncrementalTint", 100f),
            vibrance = scaled("Vibrance", 100f),
            saturation = scaled("Saturation", 100f),
            texture = scaled("Texture", 100f),
            clarity = scaled("Clarity2012", 100f),
            dehaze = scaled("Dehaze", 100f),
            vignette = vignetteAmount,
            vignetteMidpoint = centered("PostCropVignetteMidpoint", 50f, 50f, 50f, active = vignetteAmount != 0f),
            vignetteFeather = centered("PostCropVignetteFeather", 50f, 50f, 50f, active = vignetteAmount != 0f),
            grain = grainAmount,
            grainSize = centered("GrainSize", 25f, 25f, 75f, active = grainAmount > 0f),
            sharpening = sharpeningAmount,
            sharpeningMasking = if (sharpeningAmount > 0f) scaled("SharpenEdgeMasking", 100f, 0f, 1f) else {
                if (number("SharpenEdgeMasking") != null) neutralTaken += "SharpenEdgeMasking"
                0f
            },
            noiseReduction = scaled("LuminanceSmoothing", 100f, 0f, 1f),
            colorNoiseReduction = scaled("ColorNoiseReduction", 100f, 0f, 1f),
        )

        val monochrome = values["ConvertToGrayscale"]?.equals("True", ignoreCase = true) == true
        if (values.containsKey("ConvertToGrayscale")) taken += "ConvertToGrayscale"
        val mixer = ColorMixer(
            hue = BANDS.map { scaled("HueAdjustment$it", 100f) },
            saturation = BANDS.map { scaled("SaturationAdjustment$it", 100f) },
            // In black and white the mix of the colours is the gray mixer's.
            luminance = BANDS.map { scaled(if (monochrome && values.containsKey("GrayMixer$it")) "GrayMixer$it" else "LuminanceAdjustment$it", 100f) },
        )

        fun tint(hue: String, saturation: String): Tint {
            val amount = scaled(saturation, 100f, 0f, 1f)
            // A colour that nothing is left of has no hue to speak of.
            if (amount == 0f) return Tint()
            val degrees = number(hue)?.also { taken += hue } ?: 0f
            return Tint(degrees.mod(360f), amount)
        }
        val grading = ColorGrading(
            shadows = tint("SplitToningShadowHue", "SplitToningShadowSaturation"),
            midtones = tint("ColorGradeMidtoneHue", "ColorGradeMidtoneSat"),
            highlights = tint("SplitToningHighlightHue", "SplitToningHighlightSaturation"),
            balance = scaled("SplitToningBalance", 100f),
        )

        val curves = ToneCurves(
            all = curve("ToneCurvePV2012", taken),
            red = curve("ToneCurvePV2012Red", taken),
            green = curve("ToneCurvePV2012Green", taken),
            blue = curve("ToneCurvePV2012Blue", taken),
        )

        val edit = PhotoEdit(adjustments = adjustments, curves = curves, mixer = mixer, grading = grading, monochrome = monochrome)
        val skipped = HashSet<Unsupported>()
        for ((key, value) in values) {
            if (key in taken || key in neutralTaken || key in ABOUT_THE_FILE || isNeutral(value)) continue
            skipped += unsupportedGroupOf(key)
        }
        for (key in lists.keys) if (key !in taken && key !in CURVES && key !in ABOUT_THE_FILE) skipped += unsupportedGroupOf(key)
        // A curve left out for its length is said to be: a straight one, or none, is nothing left out.
        if (CURVES.any { (lists[it]?.size ?: 0) > MOST_POINTS }) skipped += Unsupported.OTHER
        // Settings that are present but come to nothing do not count as used.
        val used = taken.count { key -> key in CURVES || !isNeutral(values[key] ?: "x") }
        return ImportedPreset(name = lists["Name"]?.firstOrNull()?.takeIf { it.isNotBlank() } ?: values["Name"], edit = edit, used = used, skipped = skipped)
    }

    /**
     * The curve under [key], points of 0 to 255; straight when there is none, or it is not one. A list of more than
     * [MOST_POINTS] is not one either: a file made to be large would otherwise leave a filter too large to be read back.
     */
    private fun Settings.curve(key: String, taken: MutableSet<String>): ToneCurve {
        val points = lists[key]?.takeIf { it.size <= MOST_POINTS }?.mapNotNull { pair ->
            val parts = pair.split(',').map { it.trim().toFloatOrNull()?.takeIf { value -> value.isFinite() } }
            if (parts.size == 2 && parts[0] != null && parts[1] != null) CurvePoint((parts[0]!! / 255f).coerceIn(0f, 1f), (parts[1]!! / 255f).coerceIn(0f, 1f)) else null
        }.orEmpty().sortedBy { it.x }
        if (points.size < 2 || isDiagonal(points)) return ToneCurve()
        taken += key
        return ToneCurve(points)
    }

    // A curve of the two end points, from black to black and white to white, is no curve.
    private fun isDiagonal(points: List<CurvePoint>) = points.all { abs(it.x - it.y) < 0.002f }

    private fun isNeutral(value: String): Boolean {
        val text = value.trim()
        return text.isEmpty() || text.equals("False", true) || text.equals("None", true) || text.equals("Linear", true) ||
            text.removePrefix("+").removePrefix("-").toFloatOrNull() == 0f
    }

    private fun unsupportedGroupOf(key: String): Unsupported = when {
        key == "Temperature" || key == "Tint" || key == "WhiteBalance" -> Unsupported.WHITE_BALANCE
        key.startsWith("Camera") && key != "CameraModelRestriction" || key.startsWith("RGBTable") || key.startsWith("Lookup") -> Unsupported.PROFILE
        key.startsWith("ShadowTint") || Regex("^(Red|Green|Blue)(Hue|Saturation)$").matches(key) -> Unsupported.CALIBRATION
        key.startsWith("Parametric") -> Unsupported.PARAMETRIC_CURVE
        key.startsWith("Lens") || key.contains("Defringe") || key.contains("ChromaticAberration") || key.startsWith("AutoLateralCA") -> Unsupported.LENS
        key.startsWith("Upright") || key.startsWith("Perspective") || key.startsWith("Crop") || key.startsWith("Orientation") -> Unsupported.GEOMETRY
        key.startsWith("Sharpen") || key == "LuminanceSmoothingDetail" || key == "LuminanceNoiseReductionContrast" || key.startsWith("ColorNoiseReduction") -> Unsupported.DETAIL
        key.startsWith("PostCropVignette") || key.startsWith("Grain") || key.startsWith("Glow") -> Unsupported.EFFECTS
        key.startsWith("ColorGrade") || key.startsWith("SplitToning") -> Unsupported.GRADING
        key.contains("Corrections") || key.startsWith("Mask") -> Unsupported.MASKS
        else -> Unsupported.OTHER
    }

    /** What of [edit] [write] cannot put into a preset. Crop, straightening and lens correction are the photo's, not a look's. */
    fun leftOut(edit: PhotoEdit): Set<LeftOut> = buildSet {
        if (edit.lut?.takeIf { it.intensity > 0f } != null) add(LeftOut.LUT)
        if (edit.locals.isNotEmpty()) add(LeftOut.MASKS)
        if (edit.spots.isNotEmpty()) add(LeftOut.SPOTS)
        if (edit.adjustments.glow != 0f) add(LeftOut.GLOW)
        if (edit.autoEnhance) add(LeftOut.OLD_AUTO)
    }

    /**
     * The look of [edit] as a Lightroom preset called [name]: [parse] the other way round, on the same scales, so
     * that reading it back gives the look again to the step of Lightroom's own sliders. Only the settings the look
     * moves are written; a preset says nothing about the others, and Lightroom then leaves them as the photo has them.
     * What [leftOut] names is not in it. Lightroom's own reading of the file has not been tried.
     */
    fun write(name: String, edit: PhotoEdit, uuid: String = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.ROOT)): String {
        val settings = LinkedHashMap<String, String>()
        // A setting held to its slider and counted in Lightroom's steps; one that is no number counts as untouched.
        fun steps(value: Float, low: Float, high: Float, scale: Float): Int = if (value.isNaN()) 0 else (value.coerceIn(low, high) * scale).roundToInt()
        fun signed(key: String, value: Float) {
            val number = steps(value, -1f, 1f, 100f)
            if (number != 0) settings[key] = if (number > 0) "+$number" else "$number"
        }
        fun plain(key: String, value: Float, scale: Float = 100f): Boolean {
            val number = steps(value, 0f, 1f, scale)
            if (number != 0) settings[key] = "$number"
            return number != 0
        }
        val adjustments = edit.adjustments
        // In stops, to a hundredth as Lightroom shows it, and within the three stops this app's own slider has.
        val exposure = steps(adjustments.exposure, -3f, 3f, 100f)
        if (exposure != 0) settings["Exposure2012"] = String.format(Locale.ROOT, "%+.2f", exposure / 100f)
        signed("Contrast2012", adjustments.contrast)
        signed("Highlights2012", adjustments.highlights)
        signed("Shadows2012", adjustments.shadows)
        signed("Whites2012", adjustments.whites)
        signed("Blacks2012", adjustments.blacks)
        signed("Texture", adjustments.texture)
        signed("Clarity2012", adjustments.clarity)
        signed("Dehaze", adjustments.dehaze)
        signed("Vibrance", adjustments.vibrance)
        signed("Saturation", adjustments.saturation)
        signed("IncrementalTemperature", adjustments.temperature)
        signed("IncrementalTint", adjustments.tint)
        if (plain("Sharpness", adjustments.sharpening, 150f)) plain("SharpenEdgeMasking", adjustments.sharpeningMasking)
        plain("LuminanceSmoothing", adjustments.noiseReduction)
        plain("ColorNoiseReduction", adjustments.colorNoiseReduction)
        signed("PostCropVignetteAmount", adjustments.vignette)
        if ("PostCropVignetteAmount" in settings) {
            // Both are written with a vignette, also where they are Lightroom's own middle of 50.
            settings["PostCropVignetteMidpoint"] = (50 + steps(adjustments.vignetteMidpoint, -1f, 1f, 50f)).toString()
            settings["PostCropVignetteFeather"] = (50 + steps(adjustments.vignetteFeather, -1f, 1f, 50f)).toString()
        }
        if (plain("GrainAmount", adjustments.grain)) {
            // Lightroom's size is 25 untouched, with 25 below it and 75 above.
            settings["GrainSize"] = (25 + steps(adjustments.grainSize, -1f, 0f, 25f) + steps(adjustments.grainSize, 0f, 1f, 75f)).toString()
        }
        if (edit.monochrome) settings["ConvertToGrayscale"] = "True"
        BANDS.forEachIndexed { band, colour ->
            signed("HueAdjustment$colour", edit.mixer.hue[band])
            signed("SaturationAdjustment$colour", edit.mixer.saturation[band])
            // In black and white the mix of the colours is the gray mixer's.
            signed(if (edit.monochrome) "GrayMixer$colour" else "LuminanceAdjustment$colour", edit.mixer.luminance[band])
        }
        fun tint(hue: String, saturation: String, tint: Tint) {
            // A colour that nothing is left of has no hue to speak of.
            if (plain(saturation, tint.amount)) settings[hue] = (if (tint.hue.isFinite()) tint.hue.roundToInt().mod(360) else 0).toString()
        }
        tint("SplitToningShadowHue", "SplitToningShadowSaturation", edit.grading.shadows)
        tint("SplitToningHighlightHue", "SplitToningHighlightSaturation", edit.grading.highlights)
        tint("ColorGradeMidtoneHue", "ColorGradeMidtoneSat", edit.grading.midtones)
        signed("SplitToningBalance", edit.grading.balance)

        val curves = listOf(edit.curves.all, edit.curves.red, edit.curves.green, edit.curves.blue)
        return buildString {
            append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Latent\">\n")
            append(" <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n")
            append("  <rdf:Description rdf:about=\"\"\n    xmlns:crs=\"$CRS\"\n")
            append("   crs:PresetType=\"Normal\"\n   crs:Cluster=\"\"\n   crs:UUID=\"${escaped(uuid)}\"\n")
            append("   crs:SupportsAmount=\"False\"\n   crs:SupportsColor=\"True\"\n   crs:SupportsMonochrome=\"True\"\n")
            append("   crs:SupportsHighDynamicRange=\"True\"\n   crs:SupportsNormalDynamicRange=\"True\"\n")
            append("   crs:SupportsSceneReferred=\"True\"\n   crs:SupportsOutputReferred=\"True\"\n")
            append("   crs:CameraModelRestriction=\"\"\n   crs:Copyright=\"\"\n   crs:ContactInfo=\"\"\n")
            append("   crs:Version=\"14.0\"\n   crs:ProcessVersion=\"11.0\"\n")
            for ((key, value) in settings) append("   crs:$key=\"$value\"\n")
            append("   crs:HasSettings=\"True\">\n")
            append("   <crs:Name>\n    <rdf:Alt>\n     <rdf:li xml:lang=\"x-default\">${escaped(name.take(MOST_NAME))}</rdf:li>\n    </rdf:Alt>\n   </crs:Name>\n")
            CURVES.forEachIndexed { index, key ->
                val points = curves[index].points
                if (points.size < 2 || points.size > MOST_POINTS || isDiagonal(points) || points.any { it.x.isNaN() || it.y.isNaN() }) return@forEachIndexed
                append("   <crs:$key>\n    <rdf:Seq>\n")
                for (point in points) append("     <rdf:li>${steps(point.x, 0f, 1f, 255f)}, ${steps(point.y, 0f, 1f, 255f)}</rdf:li>\n")
                append("    </rdf:Seq>\n   </crs:$key>\n")
            }
            append("  </rdf:Description>\n </rdf:RDF>\n</x:xmpmeta>\n")
        }
    }

    /** A preset's name is one line, and no longer than this many characters in the file. */
    private const val MOST_NAME = 200

    /** One point for each level of a curve drawn from 0 to 255: more is no curve of this app's, nor one Lightroom draws. */
    private const val MOST_POINTS = 256

    /** [text] as it stands in XML, between tags or quotes; what XML cannot hold at all is left out. */
    private fun escaped(text: String): String = buildString {
        text.codePoints().forEach { point ->
            when {
                point == '&'.code -> append("&amp;")
                point == '<'.code -> append("&lt;")
                point == '>'.code -> append("&gt;")
                point == '"'.code -> append("&quot;")
                // A line break or a tab in a name becomes a space; other control characters and halves of a pair have no place in XML.
                point == '\n'.code || point == '\r'.code || point == '\t'.code -> append(' ')
                point in 0x20..0xD7FF || point in 0xE000..0xFFFD || point in 0x10000..0x10FFFF -> appendCodePoint(point)
            }
        }
    }

    /** The settings as a percentage, for showing: 0.37 as "37". */
    internal fun percent(value: Float) = (value * 100).roundToInt()
}
